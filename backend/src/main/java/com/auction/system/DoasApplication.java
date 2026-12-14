package com.auction.system;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication(exclude = org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
@EnableAsync
@ConfigurationPropertiesScan
public class DoasApplication {
    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        // Fail fast on dead peers instead of hanging on default RMI/TCP timeouts.
        System.setProperty("sun.rmi.transport.tcp.responseTimeout", "2500");
        System.setProperty("sun.rmi.transport.connectionTimeout", "1500");
        System.setProperty("sun.rmi.transport.proxy.connectTimeout", "1500");
        System.setProperty("sun.rmi.transport.tcp.handshakeTimeout", "1500");
        SpringApplication.run(DoasApplication.class, args);
    }
}
