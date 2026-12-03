package com.campuswatch.module.infra.dal.health;

import java.sql.Connection;
import java.sql.PreparedStatement;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

@Component
public class DatabaseHealthProbe {

    private final DataSource dataSource;

    public DatabaseHealthProbe(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public boolean isUp() {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT 1")) {
            statement.setQueryTimeout(2);
            statement.execute();
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
