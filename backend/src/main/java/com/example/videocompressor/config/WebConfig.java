package com.example.videocompressor.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableWebMvc
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // Allow frontend dev server origins; use allowedOriginPatterns to permit wildcard patterns while
        // still allowing credentials.
        // Only allow the dev frontend origins explicitly. The wildcard was removed to ensure
        // that credentials are handled correctly by browsers.
        registry.addMapping("/api/**")
            .allowedOriginPatterns("http://localhost:5173", "http://127.0.0.1:5173")
            .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(true);

        registry.addMapping("/actuator/**")
            .allowedOriginPatterns("http://localhost:5173", "http://127.0.0.1:5173")
            .allowedMethods("GET", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(true);
    }
}
