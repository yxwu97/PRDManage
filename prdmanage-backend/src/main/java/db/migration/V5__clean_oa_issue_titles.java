package db.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.module.issue.OaIssueTitle;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.regex.Pattern;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.jsoup.Jsoup;

public class V5__clean_oa_issue_titles extends BaseJavaMigration {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern SPACES = Pattern.compile("[\\p{javaWhitespace}\\p{Z}]+");
    private static final String PAGE = """
            SELECT s.issue_id, s.danh, s.content_hash, s.raw_rows, i.title,
                   s.applied_values->>'$.title' applied, s.applied_values->>'$.problemHtml' problem
              FROM t_issue_oa_source s JOIN t_issue i ON i.id=s.issue_id
             WHERE s.issue_id>? ORDER BY s.issue_id LIMIT 64
            """;
    private static final String UPDATE = """
            UPDATE t_issue i JOIN t_issue_oa_source s ON s.issue_id=i.id
               SET i.title=?, i.version=i.version+1, i.update_time=UTC_TIMESTAMP(3),
                   s.applied_values=JSON_SET(s.applied_values,'$.title',?)
             WHERE i.id=? AND BINARY i.title=BINARY ? AND BINARY (s.applied_values->>'$.title')=BINARY ?
               AND s.content_hash=?
            """;

    @Override
    public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        try (var page = connection.prepareStatement(PAGE); var update = connection.prepareStatement(UPDATE)) {
            long cursor = 0;
            while (true) {
                page.setLong(1, cursor);
                try (var rows = page.executeQuery()) {
                    if (!rows.next()) return;
                    do {
                        cursor = rows.getLong("issue_id");
                        repair(rows, update);
                    } while (rows.next());
                }
            }
        }
    }

    private static void repair(ResultSet row, PreparedStatement update) throws Exception {
        String current = row.getString("title");
        String applied = row.getString("applied");
        String title = replacement(current, applied, row.getString("raw_rows"), row.getString("problem"), row.getString("danh"));
        if (title == null) return;
        update.setString(1, title);
        update.setString(2, title);
        update.setLong(3, row.getLong("issue_id"));
        update.setString(4, current);
        update.setString(5, applied);
        update.setString(6, row.getString("content_hash"));
        update.executeUpdate();
    }

    static String replacement(String current, String applied, String rawRows, String problem, String danh)
            throws com.fasterxml.jackson.core.JsonProcessingException {
        // V4 stored the untrimmed proposal in the snapshot and stripped it on the issue.
        if (applied == null || !current.equals(applied.strip())) return null;
        String description = original(JSON.readTree(rawRows), problem, applied);
        if (description == null) return null;
        String title = OaIssueTitle.fromDescription(description, danh);
        return title.equals(current) && title.equals(applied) ? null : title;
    }

    static String original(JsonNode rows, String appliedProblem, String applied) {
        String single = null;
        for (var row : rows) {
            String raw = row.path("XIANGXMS").asText("");
            if (raw.isBlank()) continue;
            if (single != null && !single.equals(raw)) {
                single = null;
                break;
            }
            single = raw;
        }
        if (single != null && matchesLegacyTitle(single, applied)) return single;
        // A conflict can leave a newer raw snapshot alongside the previous automatic field values.
        var blocks = Jsoup.parseBodyFragment(appliedProblem).body().children();
        if (blocks.size() != 1 || !blocks.first().normalName().equals("p")) return null;
        String previous = blocks.first().wholeText();
        return matchesLegacyTitle(previous, applied) ? previous : null;
    }

    private static boolean matchesLegacyTitle(String raw, String applied) {
        String normalized = SPACES.matcher(raw).replaceAll(" ").strip();
        int end = Math.min(normalized.length(), 200);
        if (end < normalized.length() && Character.isHighSurrogate(normalized.charAt(end - 1))) end--;
        return normalized.substring(0, end).equals(applied);
    }
}
