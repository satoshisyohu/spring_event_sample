package com.example.springeventsample;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SpringEventSampleApplication {

    public static void main(@NotNull final String[] args) {
        SpringApplication.run(SpringEventSampleApplication.class, args);
    }

}
