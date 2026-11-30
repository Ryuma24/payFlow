package com.payflow.infrastructure.database;

import java.util.List;
import javax.sql.DataSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
@EnableConfigurationProperties(DatabaseProperties.class)
public class DatabaseConfiguration {

  @Bean
  @Primary
  public DataSource dataSource(DatabaseProperties properties, List<DatabasePlugin> plugins) {
    return plugins.stream()
        .filter(plugin -> plugin.providerId().equalsIgnoreCase(properties.getProvider()))
        .findFirst()
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "No database plugin registered for provider: " + properties.getProvider()))
        .createDataSource(properties);
  }
}
