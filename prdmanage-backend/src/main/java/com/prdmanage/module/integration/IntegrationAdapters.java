package com.prdmanage.module.integration;

import com.prdmanage.module.access.ObjectAccessAdapter;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.integration.IntegrationProjectMapper.ProjectState;
import com.prdmanage.module.integration.IntegrationTaskMapper.TaskState;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class IntegrationAdapters {
    @Bean
    ObjectAccessAdapter integrationProjectAdapter(IntegrationProjectMapper projects) {
        return new ObjectAccessAdapter() {
            @Override
            public TargetType targetType() {
                return TargetType.INTEGRATION_PROJECT;
            }

            @Override
            public Optional<Target> find(long id, Lock lock) {
                return projects.state(id, lock == Lock.SHARE ? " FOR SHARE" : "")
                        .map(project -> new Target(project.name(), project.archived()));
            }

            @Override
            public List<Long> preferredUserIds(long id) {
                return projects.state(id, "").map(ProjectState::managerId).stream().toList();
            }
        };
    }

    @Bean
    ObjectAccessAdapter integrationTaskAdapter(IntegrationTaskMapper tasks, IntegrationProjectMapper projects) {
        return new ObjectAccessAdapter() {
            @Override
            public TargetType targetType() {
                return TargetType.INTEGRATION_TASK;
            }

            @Override
            public Optional<Target> find(long id, Lock lock) {
                var task = tasks.state(id, "").orElse(null);
                if (task == null) return Optional.empty();
                String clause = lock == Lock.SHARE ? " FOR SHARE" : "";
                return projects.state(task.projectId(), clause).flatMap(project ->
                    tasks.state(id, clause).map(current -> new Target(current.name(), project.archived())));
            }

            @Override
            public List<Long> preferredUserIds(long id) {
                var task = tasks.state(id, "").orElse(null);
                if (task == null) return List.of();
                var manager = projects.state(task.projectId(), "").map(ProjectState::managerId).orElse(null);
                return Stream.of(task.ownerId(), manager).filter(Objects::nonNull).distinct().toList();
            }
        };
    }
}
