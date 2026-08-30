package com.versus.judge;

import com.versus.judge0.Judge0Client;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class JudgeServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(JudgeServiceApplication.class, args);
    }

    @Bean
    Judge0Client judge0Client(@Value("${versus.judge0.url}") String url) {
        return new Judge0Client(url);
    }
}
