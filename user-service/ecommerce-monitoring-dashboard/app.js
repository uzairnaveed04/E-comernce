
const API_BASE = "http://127.0.0.1:5600";

const pageTitles = {
    overview: "Project Overview",
    services: "Microservices",
    logs: "Logs Explorer",
    errors: "Error Monitoring",
    infrastructure: "Infrastructure",
    analytics: "Search Analytics"
};

let latestStatus = null;
let logTimer = null;

function escapeHtml(value) {
    return String(value ?? "")
        .replaceAll("&", "&amp;")
        .replaceAll("<", "&lt;")
        .replaceAll(">", "&gt;")
        .replaceAll('"', "&quot;");
}

function formatTime(value) {
    if (!value) return "—";
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return escapeHtml(value);
    return date.toLocaleString();
}

function serviceName(id) {
    const match = latestStatus?.services?.find(service => service.id === id);
    return match ? match.name : (id || "Unknown");
}

function exceptionName(log) {
    const fromMessage = String(log.message || "").match(/exception=([^\s]+)/);
    if (fromMessage) return fromMessage[1].split(".").pop();
    if (log.stack_trace) return String(log.stack_trace).split(/[:\n]/)[0];
    return log.logger_name || "—";
}

function whereText(log) {
    const pathMatch = String(log.message || "").match(/path=(\S+)/);
    const statusMatch = String(log.message || "").match(/status=(\d+)/);
    const parts = [];

    if (statusMatch) parts.push("HTTP " + statusMatch[1]);
    if (pathMatch) parts.push(pathMatch[1]);
    if (log.logger_name) parts.push(log.logger_name);

    return parts.join(" · ") || "—";
}

function pill(up, errors, logFile) {
    if (!up) return `<span class="pill gray-pill">Down</span>`;
    if (errors > 0) {
        return `<span class="pill red-pill">${errors} error${errors === 1 ? "" : "s"}</span>`;
    }
    if (!logFile) return `<span class="pill yellow-pill">Up · no log file yet</span>`;
    return `<span class="pill green-pill">Up</span>`;
}

function renderServices() {
    const services = latestStatus?.services || [];
    const overview = document.getElementById("overview-services");
    const cards = document.getElementById("service-cards");

    if (!overview || !cards) return;

    if (!services.length) {
        overview.innerHTML = `<div class="empty-state"><strong>Waiting for status</strong></div>`;
        cards.innerHTML = "";
        return;
    }

    overview.innerHTML = services.map(service => `
        <div class="service-row">
            <div class="service-icon">
                <i data-lucide="${escapeHtml(service.icon)}"></i>
            </div>
            <div class="service-info">
                <strong>${escapeHtml(service.name)}</strong>
                <small>localhost:${service.port} · ${service.logs} logs</small>
            </div>
            ${pill(service.up, service.errors, service.logFile)}
        </div>
    `).join("");

    cards.innerHTML = services.map(service => `
        <div class="service-card">
            <div class="service-card-icon">
                <i data-lucide="${escapeHtml(service.icon)}"></i>
            </div>
            <h3>${escapeHtml(service.name)}</h3>
            <p>${escapeHtml(service.description)}</p>
            <div class="service-meta">
                localhost:${service.port} · service id
                <code>${escapeHtml(service.id)}</code>
            </div>
            ${pill(service.up, service.errors, service.logFile)}
        </div>
    `).join("");

    refreshIcons();
}

function logRow(log) {
    const level = escapeHtml(log.level || "INFO");

    return `<tr>
        <td>${formatTime(log["@timestamp"])}</td>
        <td>${escapeHtml(serviceName(log.service))}</td>
        <td class="level level-${level}">${level}</td>
        <td class="log-message" title="${escapeHtml(log.message)}">
            ${escapeHtml(log.message)}
        </td>
    </tr>`;
}

function renderRecent(logs) {
    const container = document.getElementById("recent-logs");
    if (!container) return;

    if (!logs.length) {
        container.className = "empty-state";
        container.innerHTML = `
            <i data-lucide="scroll-text"></i>
            <strong>No logs indexed yet</strong>
            <span>Restart services so they write logs/application.json.</span>
        `;
        refreshIcons();
        return;
    }

    container.className = "";

    container.innerHTML = `<div class="table-wrapper"><table>
        <thead>
            <tr>
                <th>TIMESTAMP</th>
                <th>SERVICE</th>
                <th>LEVEL</th>
                <th>MESSAGE</th>
            </tr>
        </thead>
        <tbody>${logs.slice(0, 8).map(logRow).join("")}</tbody>
    </table></div>`;
}

function renderLogs(logs) {
    const body = document.getElementById("logs-table");
    if (!body) return;

    if (!logs.length) {
        body.innerHTML = `
            <tr><td colspan="5" class="empty-cell">
                No logs match these filters.
            </td></tr>`;
        return;
    }

    body.innerHTML = logs.map(log => {
        const level = escapeHtml(log.level || "INFO");

        return `<tr>
            <td>${formatTime(log["@timestamp"])}</td>
            <td>${escapeHtml(serviceName(log.service))}</td>
            <td class="level level-${level}">${level}</td>
            <td class="log-message" title="${escapeHtml(log.message)}">
                ${escapeHtml(log.message)}
            </td>
            <td>${escapeHtml(whereText(log))}</td>
        </tr>`;
    }).join("");
}

function renderErrors(logs, status) {
    const total = document.getElementById("err-total");
    const warns = document.getElementById("err-warns");
    const affected = document.getElementById("err-services");
    const latest = document.getElementById("err-latest");
    const latestService = document.getElementById("err-latest-service");

    if (!total || !warns || !affected || !latest || !latestService) return;

    total.textContent = status?.totals?.errors ?? "—";
    warns.textContent = status?.totals?.warns ?? "—";
    affected.textContent = status?.totals?.affected ?? "—";

    const latestLog = logs[0];

    latest.textContent = latestLog
        ? formatTime(latestLog["@timestamp"])
        : "None";

    latestService.textContent = latestLog
        ? serviceName(latestLog.service)
        : "No error indexed yet";

    const byService = document.getElementById("error-by-service");
    const services = status?.services || [];

    if (byService) {
        byService.innerHTML = services.map(service => `
            <div class="service-row">
                <div class="service-icon">
                    <i data-lucide="${escapeHtml(service.icon)}"></i>
                </div>
                <div class="service-info">
                    <strong>${escapeHtml(service.name)}</strong>
                    <small>
                        ${service.errors} errors · ${service.logs} indexed logs
                    </small>
                </div>
                ${service.errors
                    ? `<span class="pill red-pill">Needs attention</span>`
                    : `<span class="pill green-pill">Clear</span>`}
            </div>
        `).join("");
    }

    const body = document.getElementById("errors-table");
    if (!body) return;

    if (!logs.length) {
        body.innerHTML = `
            <tr><td colspan="4" class="empty-cell">
                No ERROR logs yet. Warnings still appear in Logs Explorer.
            </td></tr>`;
        refreshIcons();
        return;
    }

    body.innerHTML = logs.map((log, index) => `
        <tr class="clickable-row" data-error="${index}">
            <td>${formatTime(log["@timestamp"])}</td>
            <td>${escapeHtml(serviceName(log.service))}</td>
            <td>${escapeHtml(exceptionName(log))}</td>
            <td class="log-message" title="${escapeHtml(log.message)}">
                ${escapeHtml(log.message)}
            </td>
        </tr>
        <tr class="stack-row" id="stack-${index}" hidden>
            <td colspan="4">
                <strong>${escapeHtml(whereText(log))}</strong>
                <pre class="stack">${escapeHtml(
                    log.stack_trace || "No stack trace was attached to this log line."
                )}</pre>
            </td>
        </tr>
    `).join("");

    body.querySelectorAll("[data-error]").forEach(row => {
        row.addEventListener("click", () => {
            const detail = document.getElementById(
                "stack-" + row.dataset.error
            );
            if (detail) detail.hidden = !detail.hidden;
        });
    });

    refreshIcons();
}

async function fetchJSON(url) {
    const response = await fetch(url);

    if (!response.ok) {
        throw new Error(
            `API request failed: ${response.status} ${response.statusText} (${url})`
        );
    }

    return response.json();
}

async function loadLogs() {
    const search = document.getElementById("log-search");
    const serviceFilter = document.getElementById("service-filter");
    const levelFilter = document.getElementById("level-filter");

    if (!search || !serviceFilter || !levelFilter) return;

    const params = new URLSearchParams({
        q: search.value.trim(),
        service: serviceFilter.value,
        level: levelFilter.value
    });

    const data = await fetchJSON(
        `${API_BASE}/api/logs?${params.toString()}`
    );

    renderLogs(data.logs || []);
    renderRecent(data.logs || []);
}

async function refreshDashboard() {
    const status = await fetchJSON(`${API_BASE}/api/status`);
    latestStatus = status;

    const dot = document.getElementById("os-dot");
    const notice = document.getElementById("status-notice");

    const connected = status.opensearch?.ok;

    if (dot) dot.classList.toggle("gray", !connected);
    if (notice) notice.classList.toggle("error", !connected);

    document.getElementById("os-status-text").textContent = connected
        ? `Connected · cluster ${status.opensearch.status}`
        : "OpenSearch is not reachable";

    document.getElementById("os-status-detail").textContent = connected
        ? `${status.opensearch.cluster} · ${status.opensearch.index}`
        : (status.opensearch?.error || "localhost:9200");

    document.getElementById("notice-title").textContent = connected
        ? "OpenSearch is receiving logs."
        : "OpenSearch is not reachable on localhost:9200.";

    document.getElementById("notice-text").textContent = connected
        ? "Restart any service that still shows no log file yet. New errors will appear as they are indexed."
        : "Start the OpenSearch container, then refresh this page.";

    const osPill = connected ? "green-pill" : "red-pill";
    const osLabel = connected ? "Connected" : "Down";

    for (const id of ["overview-os-pill", "infra-os-pill"]) {
        const pillNode = document.getElementById(id);
        if (pillNode) {
            pillNode.className = "pill " + osPill;
            pillNode.textContent = osLabel;
        }
    }

    const infraMeta = document.getElementById("infra-os-meta");
    if (infraMeta) {
        infraMeta.textContent =
            `Endpoint: localhost:9200 · index ${status.opensearch?.index || "ecommerce-logs"}`;
    }

    const running = document.getElementById("stat-running");
    const runningLabel = document.getElementById("stat-running-label");
    const logs = document.getElementById("stat-logs");
    const errors = document.getElementById("stat-errors");

    if (running) {
        running.textContent =
            `${status.totals?.running ?? 0}/${status.services?.length ?? 0}`;
    }

    if (runningLabel) {
        runningLabel.textContent = "Microservice port availability";
    }

    if (logs) logs.textContent = status.totals?.logs ?? 0;
    if (errors) errors.textContent = status.totals?.errors ?? 0;

    renderServices();

    const errorsData = await fetchJSON(`${API_BASE}/api/errors`);
    renderErrors(errorsData.logs || [], status);

    await loadLogs();
}

function navigateTo(page) {
    const target = document.getElementById(page);
    if (!target) return;

    document.querySelectorAll(".page-section").forEach(section => {
        section.classList.remove("active");
    });

    target.classList.add("active");

    document.querySelectorAll(".nav-item").forEach(button => {
        button.classList.toggle("active", button.dataset.page === page);
    });

    document.getElementById("page-title").textContent =
        pageTitles[page] || "Dashboard";

    document.getElementById("breadcrumb").textContent =
        pageTitles[page] || "Dashboard";

    window.scrollTo({ top: 0, behavior: "smooth" });
    refreshIcons();
}

document.querySelectorAll(".nav-item").forEach(button => {
    button.addEventListener("click", () => {
        navigateTo(button.dataset.page);
    });
});

document.querySelectorAll("[data-goto]").forEach(button => {
    button.addEventListener("click", () => {
        navigateTo(button.dataset.goto);
    });
});

document.getElementById("refresh-btn").addEventListener("click", () => {
    refreshDashboard().catch(error => console.error(error));
});

document.getElementById("log-search").addEventListener("input", () => {
    clearTimeout(logTimer);
    logTimer = setTimeout(() => {
        loadLogs().catch(console.error);
    }, 250);
});

document.getElementById("service-filter").addEventListener("change", () => {
    loadLogs().catch(console.error);
});

document.getElementById("level-filter").addEventListener("change", () => {
    loadLogs().catch(console.error);
});

function refreshIcons() {
    if (window.lucide) {
        window.lucide.createIcons();
    }
}

refreshIcons();

refreshDashboard().catch(error => {
    console.error("Dashboard loading error:", error);

    const title = document.getElementById("notice-title");
    const detail = document.getElementById("notice-text");

    if (title) title.textContent = "Dashboard API is not available.";
    if (detail) detail.textContent = error.message;
});

setInterval(() => {
    refreshDashboard().catch(error => {
        console.error("Dashboard refresh error:", error);
    });
}, 5000);
