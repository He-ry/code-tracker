package com.tracker.demo.config;

import com.tracker.framework.config.swagger.SpringDocAutoConfiguration;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DemoWebConfig {

    @Bean
    public GroupedOpenApi DemoGroupedOpenApi() {
        return SpringDocAutoConfiguration.buildGroupedOpenApi("Demo模块", "com.tracker.demo");
    }
}
