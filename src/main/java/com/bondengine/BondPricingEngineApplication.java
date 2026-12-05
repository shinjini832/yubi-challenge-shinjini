package com.bondengine;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the deterministic High-Precision Bond Pricing Engine.
 */
@SpringBootApplication
public class BondPricingEngineApplication {

    /**
     * Launches the Spring Boot application.
     *
     * @param args command-line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(BondPricingEngineApplication.class, args);
    }
}
