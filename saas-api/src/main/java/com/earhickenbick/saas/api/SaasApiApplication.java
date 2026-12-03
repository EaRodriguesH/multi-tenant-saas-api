package com.earhickenbick.saas.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(
        scanBasePackages = "com.earhickenbick.saas",
        exclude = UserDetailsServiceAutoConfiguration.class
)
@EntityScan(basePackages = "com.earhickenbick.saas.persistence.entity")
@EnableJpaRepositories(basePackages = "com.earhickenbick.saas.persistence.repository")
@ConfigurationPropertiesScan(basePackages = "com.earhickenbick.saas.api.config")
public class SaasApiApplication {
    public static void main(String[] args) {
        SpringApplication.run(SaasApiApplication.class, args);
    }
}
