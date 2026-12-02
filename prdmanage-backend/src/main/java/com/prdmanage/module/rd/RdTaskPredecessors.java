package com.prdmanage.module.rd;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class RdTaskPredecessors {
    static final String NONE = "0";
    private static final String FIELD = "predecessorTaskIds";
    private final RdTaskMapper tasks;

    RdTaskPredecessors(RdTaskMapper tasks) {
        this.tasks = tasks;
    }

    /** Called under the project's write lock before updating the dependency graph. */
    String validate(long projectId, Long taskId, String input) {
        List<Long> requested = parse(input);
        String normalized = encode(requested);
        if (normalized.length() > 500) {
            throw RdChecks.field(FIELD, "前置任务标识长度不能超过 500 字符");
        }
        if (requested.isEmpty()) return NONE;

        var graph = new HashMap<Long, List<Long>>();
        for (var row : tasks.dependencyRows(projectId)) {
            graph.put(row.id(), parse(row.predecessorTaskIds()));
        }
        if (!graph.keySet().containsAll(requested)) {
            throw RdChecks.field(FIELD, "前置任务必须存在且属于当前项目");
        }
        if (taskId != null) {
            if (requested.contains(taskId)) throw RdChecks.field(FIELD, "任务不能将自身设为前置任务");
            requireAcyclic(taskId, requested, graph);
        }
        return normalized;
    }

    private static void requireAcyclic(long taskId, List<Long> requested, Map<Long, List<Long>> graph) {
        var pending = new ArrayDeque<>(requested);
        var visited = new HashSet<Long>();
        while (!pending.isEmpty()) {
            long predecessor = pending.removeFirst();
            if (predecessor == taskId) {
                throw RdChecks.field(FIELD, "前置任务不能形成循环依赖");
            }
            if (visited.add(predecessor)) {
                pending.addAll(graph.getOrDefault(predecessor, List.of()));
            }
        }
    }

    static List<Long> parse(String input) {
        if (input == null || input.isBlank() || NONE.equals(input.strip())) return List.of();
        var ids = new LinkedHashSet<Long>();
        for (String token : input.replace('，', ',').split(",", -1)) {
            String text = token.strip();
            if (!text.matches("[1-9][0-9]{0,18}")) {
                throw RdChecks.field(FIELD, "请提供英文逗号分隔的正整数任务标识");
            }
            try {
                ids.add(Long.parseLong(text));
            } catch (NumberFormatException failure) {
                throw RdChecks.field(FIELD, "前置任务标识超出有效范围");
            }
        }
        return List.copyOf(ids);
    }

    static String encode(List<Long> ids) {
        return ids.isEmpty() ? NONE : ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }
}
