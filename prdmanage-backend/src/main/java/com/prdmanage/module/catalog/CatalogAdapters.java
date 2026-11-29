package com.prdmanage.module.catalog;

import com.prdmanage.module.access.ObjectAccessAdapter;
import com.prdmanage.module.access.TargetType;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration
class CatalogAdapters {

    @Bean
    ObjectAccessAdapter hardwareProductAdapter(JdbcClient jdbc) {
        return new CatalogAdapter(jdbc, TargetType.HARDWARE_PRODUCT, "t_product");
    }

    @Bean
    ObjectAccessAdapter softwareProductAdapter(JdbcClient jdbc) {
        return new CatalogAdapter(jdbc, TargetType.SOFTWARE_PRODUCT, "t_software_product");
    }

    @Bean
    ObjectAccessAdapter deviceModelAdapter(JdbcClient jdbc) {
        return new CatalogAdapter(jdbc, TargetType.DEVICE_MODEL, "t_device_model");
    }

    private record CatalogAdapter(JdbcClient jdbc, TargetType targetType, String table) implements ObjectAccessAdapter {
        @Override
        public Optional<Target> find(long id, Lock lock) {
            String sql = "SELECT name FROM " + table + " WHERE id=:id" + (lock == Lock.SHARE ? " FOR SHARE" : "");
            return jdbc.sql(sql).param("id", id).query(String.class).optional().map(name -> new Target(name, false));
        }

        @Override
        public List<Long> preferredUserIds(long id) {
            return jdbc.sql("SELECT maintainer_id FROM " + table + " WHERE id=:id AND maintainer_id IS NOT NULL")
                    .param("id", id).query(Long.class).list();
        }
    }
}
