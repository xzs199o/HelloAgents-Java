package com.helloagents;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * HelloAgents-Java — Spring Boot 启动入口。
 * <p>
 * 对应 Python 版本: {@code hello_agents/__init__.py}
 */
@SpringBootApplication
@EnableConfigurationProperties
@MapperScan("com.helloagents.repository.mapper")
public class HelloAgentsApplication {

    public static void main(String[] args) {
        SpringApplication.run(HelloAgentsApplication.class, args);
    }
}
