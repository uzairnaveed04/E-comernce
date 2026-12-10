const http = require("http");
const fs = require("fs");
const path = require("path");
const net = require("net");

const PORT = 5600;
const OPENSEARCH = process.env.OPENSEARCH_URL || "http://127.0.0.1:9200";
const INDEX = "ecommerce-logs";
const DASHBOARD_DIR = __dirname;
const STATE_FILE = path.join(DASHBOARD_DIR, ".shipper-state.json");

const SERVICES = [
    { id: "user-service", name: "User Service", port: 8080, icon: "users", description: "Authentication and user management", file: path.resolve(DASHBOARD_DIR, "../logs/application.json") },
    { id: "product", name: "Product Service", port: 8082, icon: "package", description: "Product catalog and search", file: path.resolve(DASHBOARD_DIR, "../../product/logs/application.json") },
    { id: "cart", name: "Cart Service", port: 8083, icon: "shopping-cart", description: "Shopping cart management", file: path.resolve(DASHBOARD_DIR, "../../Cart/logs/application.json") },
    { id: "oder", name: "Order Service", port: 8084, icon: "shopping-bag", description: "Order processing", file: path.resolve(DASHBOARD_DIR, "../../oder/logs/application.json") },
    { id: "payment", name: "Payment Service", port: 8085, icon: "credit-card", description: "Payment processing", file: path.resolve(DASHBOARD_DIR, "../../payment/logs/application.json") }
];

const offsets = loadState();

function loadState() {
    try {
        return JSON.parse(fs.readFileSync(STATE_FILE, "utf8"));
    } catch {
        return {};
    }
}

function saveState() {
    fs.writeFileSync(STATE_FILE, JSON.stringify(offsets, null, 2));
}

async function os(pathname, options = {}) {
    const response = await fetch(OPENSEARCH + pathname, {
        method: options.method || "GET",
        headers: { "Content-Type": options.contentType || "application/json" },
        body: options.body
    });
    const text = await response.text();
    let json = null;
    try {
        json = text ? JSON.parse(text) : null;
    } catch {
        json = { raw: text };
    }
    if (!response.ok) {
        const error = new Error(json?.error?.reason || text || response.statusText);
        error.status = response.status;
        error.body = json;
        throw error;
    }
    return json;
}

async function ensureIndex() {
    await os("/_index_template/ecommerce-logs", {
        method: "PUT",
        body: JSON.stringify({
            index_patterns: [INDEX],
            template: {
                mappings: {
                    properties: {
                        "@timestamp": { type: "date" },
                        service: { type: "keyword" },
                        level: { type: "keyword" },
                        logger_name: { type: "keyword" },
                        thread_name: { type: "keyword" },
                        message: { type: "text" },
                        stack_trace: { type: "text" }
                    }
                }
            }
        })
    });
    const exists = await fetch(OPENSEARCH + "/" + INDEX, { method: "HEAD" });
    if (exists.status === 404) {
        await os("/" + INDEX, { method: "PUT", body: "{}" });
    }
}

async function bulk(docs) {
    if (!docs.length) return true;
    const body = docs.map(doc =>
        JSON.stringify({ index: { _index: INDEX } }) + "\n" + JSON.stringify(doc) + "\n"
    ).join("");
    const result = await os("/_bulk?refresh=true", {
        method: "POST",
        contentType: "application/x-ndjson",
        body
    });
    if (result.errors) {
        const failed = (result.items || []).find(item => item.index && item.index.error);
        throw new Error(failed?.index?.error?.reason || "OpenSearch bulk index failed");
    }
    return true;
}

function readNewLines(file, serviceId) {
    if (!fs.existsSync(file)) return [];
    const size = fs.statSync(file).size;
    let offset = offsets[file] || 0;
    if (size < offset) offset = 0;
    if (size === offset) return [];

    const length = size - offset;
    const buffer = Buffer.alloc(length);
    const fd = fs.openSync(file, "r");
    try {
        fs.readSync(fd, buffer, 0, length, offset);
    } finally {
        fs.closeSync(fd);
    }

    let text = buffer.toString("utf8");
    let consumed = length;
    if (!text.endsWith("\n")) {
        const cut = text.lastIndexOf("\n");
        if (cut < 0) return [];
        text = text.slice(0, cut + 1);
        consumed = Buffer.byteLength(text);
    }

    const docs = [];
    for (const line of text.split("\n")) {
        const trimmed = line.trim();
        if (!trimmed) continue;
        try {
            const doc = JSON.parse(trimmed);
            if (!doc.service) doc.service = serviceId;
            docs.push(doc);
        } catch {
            // Skip a torn line rather than blocking the file.
        }
    }
    return { docs, nextOffset: offset + consumed, file };
}

async function shipOnce() {
    for (const service of SERVICES) {
        const batch = readNewLines(service.file, service.id);
        if (!batch || !batch.docs) continue;
        if (batch.docs.length === 0) {
            offsets[service.file] = batch.nextOffset;
            continue;
        }
        await bulk(batch.docs);
        offsets[service.file] = batch.nextOffset;
        saveState();
        console.log(`Indexed ${batch.docs.length} log line(s) from ${service.name}`);
    }
    saveState();
}

function portOpen(port) {
    return new Promise(resolve => {
        const socket = net.connect({ port, host: "127.0.0.1" });
        const done = (up) => {
            socket.destroy();
            resolve(up);
        };
        socket.setTimeout(700);
        socket.on("connect", () => done(true));
        socket.on("timeout", () => done(false));
        socket.on("error", () => done(false));
    });
}

async function searchLogs({ service, level, q, size }) {
    const filters = [];
    if (service) filters.push({ term: { service } });
    if (level) filters.push({ term: { level } });
    const must = [];
    if (q) {
        must.push({
            simple_query_string: {
                query: q,
                fields: ["message", "stack_trace", "logger_name", "service"],
                default_operator: "and"
            }
        });
    }
    const body = {
        size: Math.min(Number(size) || 80, 200),
        sort: [{ "@timestamp": { order: "desc", unmapped_type: "date" } }],
        query: { bool: { filter: filters, must } }
    };
    try {
        return await os(`/${INDEX}/_search`, { method: "POST", body: JSON.stringify(body) });
    } catch (error) {
        if (error.status === 404) return { hits: { hits: [], total: { value: 0 } } };
        throw error;
    }
}

function hitsOf(result) {
    return (result.hits?.hits || []).map(hit => hit._source || {});
}

async function statusPayload() {
    let cluster = null;
    let opensearchOk = false;
    let opensearchError = null;
    try {
        cluster = await os("/_cluster/health");
        opensearchOk = true;
    } catch (error) {
        opensearchError = error.message;
    }

    const counts = { logs: 0, errors: 0, warns: 0, byService: {} };
    if (opensearchOk) {
        try {
            const agg = await os(`/${INDEX}/_search`, {
                method: "POST",
                body: JSON.stringify({
                    size: 0,
                    aggs: {
                        by_service: { terms: { field: "service", size: 10 } },
                        errors: { filter: { term: { level: "ERROR" } }, aggs: { by_service: { terms: { field: "service", size: 10 } } } },
                        warns: { filter: { term: { level: "WARN" } } }
                    }
                })
            });
            counts.logs = agg.hits?.total?.value || 0;
            counts.errors = agg.aggregations?.errors?.doc_count || 0;
            counts.warns = agg.aggregations?.warns?.doc_count || 0;
            for (const bucket of agg.aggregations?.by_service?.buckets || []) {
                counts.byService[bucket.key] = { logs: bucket.doc_count, errors: 0 };
            }
            for (const bucket of agg.aggregations?.errors?.by_service?.buckets || []) {
                counts.byService[bucket.key] = counts.byService[bucket.key] || { logs: 0, errors: 0 };
                counts.byService[bucket.key].errors = bucket.doc_count;
            }
        } catch (error) {
            if (error.status !== 404) opensearchError = error.message;
        }
    }

    const services = [];
    for (const service of SERVICES) {
        services.push({
            ...publicService(service),
            up: await portOpen(service.port),
            logFile: fs.existsSync(service.file),
            logs: counts.byService[service.id]?.logs || 0,
            errors: counts.byService[service.id]?.errors || 0
        });
    }

    return {
        opensearch: {
            ok: opensearchOk,
            url: OPENSEARCH,
            index: INDEX,
            status: cluster?.status || "down",
            cluster: cluster?.cluster_name || null,
            error: opensearchError
        },
        totals: {
            logs: counts.logs,
            errors: counts.errors,
            warns: counts.warns,
            running: services.filter(service => service.up).length,
            affected: services.filter(service => service.errors > 0).length
        },
        services
    };
}

function publicService(service) {
    return {
        id: service.id,
        name: service.name,
        port: service.port,
        icon: service.icon,
        description: service.description
    };
}

function contentType(file) {
    if (file.endsWith(".html")) return "text/html; charset=utf-8";
    if (file.endsWith(".css")) return "text/css; charset=utf-8";
    if (file.endsWith(".js")) return "text/javascript; charset=utf-8";
    return "application/octet-stream";
}

function sendJson(res, status, body) {
    const payload = JSON.stringify(body);
    res.writeHead(status, { "Content-Type": "application/json; charset=utf-8" });
    res.end(payload);
}

const server = http.createServer(async (req, res) => {
    try {
        const url = new URL(req.url, "http://127.0.0.1");
        if (url.pathname === "/api/status") {
            sendJson(res, 200, await statusPayload());
            return;
        }
        if (url.pathname === "/api/logs") {
            const result = await searchLogs({
                service: url.searchParams.get("service") || "",
                level: url.searchParams.get("level") || "",
                q: url.searchParams.get("q") || "",
                size: url.searchParams.get("size") || 80
            });
            sendJson(res, 200, { logs: hitsOf(result) });
            return;
        }
        if (url.pathname === "/api/errors") {
            const result = await searchLogs({
                service: url.searchParams.get("service") || "",
                level: "ERROR",
                q: "",
                size: 40
            });
            sendJson(res, 200, { logs: hitsOf(result) });
            return;
        }

        let relative = decodeURIComponent(url.pathname);
        if (relative === "/") relative = "/index.html";
        const file = path.normalize(path.join(DASHBOARD_DIR, relative));
        if (!file.startsWith(DASHBOARD_DIR) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) {
            const fallback = path.join(DASHBOARD_DIR, "index.html");
            const spaced = path.join(DASHBOARD_DIR, " index.html");
            const chosen = fs.existsSync(fallback) ? fallback : spaced;
            res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
            fs.createReadStream(chosen).pipe(res);
            return;
        }
        res.writeHead(200, { "Content-Type": contentType(file) });
        fs.createReadStream(file).pipe(res);
    } catch (error) {
        sendJson(res, 500, { error: error.message });
    }
});

async function start() {
    await ensureIndex();
    server.listen(PORT, "127.0.0.1", () => {
        console.log(`E-commerce monitoring dashboard: http://127.0.0.1:${PORT}`);
        console.log(`Shipping logs into ${OPENSEARCH}/${INDEX}`);
    });
    const tick = async () => {
        try {
            await shipOnce();
        } catch (error) {
            console.error("Log shipping failed:", error.message);
        }
    };
    await tick();
    setInterval(tick, 2000);
}

start().catch(error => {
    console.error("Could not start monitoring dashboard:", error.message);
    process.exit(1);
});
