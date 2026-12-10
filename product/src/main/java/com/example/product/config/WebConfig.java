
package com.example.product.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;
import java.nio.file.Paths;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final StorageProperties storageProperties;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {

        // Existing uploaded product images
        Path uploadPath = Paths.get(storageProperties.getUploadDir())
                .toAbsolutePath()
                .normalize();

        String location = uploadPath.toUri().toString();

        if (!location.endsWith("/")) {
            location = location + "/";
        }

        registry.addResourceHandler("/uploads/products/**")
                .addResourceLocations(location);

        // Local product images
        registry.addResourceHandler("/products/**")
                .addResourceLocations("classpath:/static/products/");
    }
}
