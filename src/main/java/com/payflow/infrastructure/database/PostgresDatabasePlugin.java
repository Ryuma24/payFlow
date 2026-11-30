package com.payflow.infrastructure.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

@Component
public class PostgresDatabasePlugin implements DatabasePlugin {

  @Override
  public String providerId() {
    return "postgres";
  }

  @Override
  public DataSource createDataSource(DatabaseProperties properties) {
    if (!properties.getUrl().startsWith("jdbc:postgresql:")) {
      throw new IllegalStateException(
          "The postgres database plugin requires a jdbc:postgresql URL");
    }
    if (properties.getMinimumIdle() > properties.getMaximumPoolSize()) {
      throw new IllegalStateException("Database minimum-idle cannot exceed maximum-pool-size");
    }

    HikariConfig configuration = new HikariConfig();
    configuration.setPoolName("pay-flow-postgres");
    configuration.setJdbcUrl(properties.getUrl());
    configuration.setUsername(properties.getUsername());
    configuration.setPassword(properties.getPassword());
    configuration.setDriverClassName(properties.getDriverClassName());
    configuration.setMaximumPoolSize(properties.getMaximumPoolSize());
    configuration.setMinimumIdle(properties.getMinimumIdle());
    configuration.setConnectionTimeout(properties.getConnectionTimeoutMs());
    return new HikariDataSource(configuration);
  }
}
