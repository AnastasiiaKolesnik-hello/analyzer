package com.example.smartpromo;

import com.example.smartpromo.config.RulesProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(RulesProperties.class)
public class SmartPromoEngineApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartPromoEngineApplication.class, args);
    }
}

