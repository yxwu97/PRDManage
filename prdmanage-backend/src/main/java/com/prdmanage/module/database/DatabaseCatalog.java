package com.prdmanage.module.database;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class DatabaseCatalog {

    private static final String DICTIONARY = "db/schema-descriptions.json";
    private static final String OTHER_MODULE = "其他表";
    private static final String UNKNOWN_DESCRIPTION = "—";
    private static final Pattern CREDENTIAL_COLUMN = Pattern.compile(
            "(?i)^(password|password_hash|passwd|secret|secret_key|api_key|private_key|access_token|refresh_token|token_digest)$");

    private final Dictionary dictionary;
    private final List<String> modules;

    public DatabaseCatalog(ObjectMapper objectMapper) {
        try (var input = new ClassPathResource(DICTIONARY).getInputStream()) {
            dictionary = objectMapper.readValue(input, Dictionary.class);
            validate(dictionary);
            modules = List.copyOf(dictionary.modules());
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException("无法加载数据库查看语义字典 " + DICTIONARY, exception);
        }
    }

    public String moduleOf(String tableName) {
        var table = dictionary.tables().get(tableName);
        return table == null ? OTHER_MODULE : table.module();
    }

    public String tableDescription(String tableName, String dbComment) {
        if (hasText(dbComment)) {
            return dbComment.strip();
        }
        var table = dictionary.tables().get(tableName);
        return table == null ? UNKNOWN_DESCRIPTION : table.description();
    }

    public String columnDescription(String tableName, String columnName, String dbComment) {
        if (hasText(dbComment)) {
            return dbComment.strip();
        }
        var table = dictionary.tables().get(tableName);
        var specific = table == null ? null : table.columns().get(columnName);
        return specific == null
                ? dictionary.commonColumns().getOrDefault(columnName, UNKNOWN_DESCRIPTION)
                : specific;
    }

    public boolean isMasked(String tableName, String columnName) {
        return dictionary.maskedColumns().contains(tableName + "." + columnName)
                || CREDENTIAL_COLUMN.matcher(columnName).matches();
    }

    public List<String> orderedModules() {
        return modules;
    }

    private static void validate(Dictionary dictionary) {
        if (dictionary == null || dictionary.modules() == null || dictionary.modules().isEmpty()
                || dictionary.tables() == null || dictionary.tables().isEmpty()
                || dictionary.maskedColumns() == null || dictionary.maskedColumns().isEmpty()) {
            throw new IllegalArgumentException("规范字典缺少模块、数据表或屏蔽列");
        }
        var modules = new HashSet<>(dictionary.modules());
        if (modules.size() != dictionary.modules().size() || modules.contains(OTHER_MODULE)
                || modules.stream().anyMatch(module -> !hasText(module))) {
            throw new IllegalArgumentException("规范字典模块名称无效");
        }
        validateDescriptions(dictionary.commonColumns());
        dictionary.tables().forEach((name, table) -> {
            if (!hasText(name) || table == null || !modules.contains(table.module()) || !hasText(table.description())) {
                throw new IllegalArgumentException("规范字典的数据表说明无效");
            }
            validateDescriptions(table.columns());
        });
        for (var masked : dictionary.maskedColumns()) {
            String[] parts = masked == null ? new String[0] : masked.split("\\.", -1);
            if (parts.length != 2 || !dictionary.tables().containsKey(parts[0])
                    || !dictionary.tables().get(parts[0]).columns().containsKey(parts[1])) {
                throw new IllegalArgumentException("规范字典的屏蔽列无效");
            }
        }
    }

    private static void validateDescriptions(Map<String, String> columns) {
        if (columns == null || columns.entrySet().stream()
                .anyMatch(entry -> !hasText(entry.getKey()) || !hasText(entry.getValue()))) {
            throw new IllegalArgumentException("规范字典的字段说明无效");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record Dictionary(List<String> modules, Map<String, String> commonColumns, Set<String> maskedColumns,
                              Map<String, TableDescription> tables) {}

    private record TableDescription(String module, String description, Map<String, String> columns) {}
}
