package com.vexor.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@ComponentScan(basePackages = "com.vexor")
@EntityScan(basePackages = "com.vexor.domain.entity")
@EnableJpaRepositories(basePackages = "com.vexor.domain.repository")
public class VexorPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(VexorPlatformApplication.class, args);
    }
}
