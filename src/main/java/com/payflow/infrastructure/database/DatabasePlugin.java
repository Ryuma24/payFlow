package com.payflow.infrastructure.database;

import javax.sql.DataSource;

/** A database implementation that can be selected through configuration. */
public interface DatabasePlugin {

  String providerId();

  DataSource createDataSource(DatabaseProperties properties);
}
