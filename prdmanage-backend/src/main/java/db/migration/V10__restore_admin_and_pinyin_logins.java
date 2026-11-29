package db.migration;

import com.prdmanage.module.system.PersonLoginName;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V10__restore_admin_and_pinyin_logins extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        var records = new LinkedHashMap<Long, Person>();
        var used = new HashMap<String, Long>();
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT u.id,u.user_no,u.display_name,u.is_system_admin,h.object_id AS original_admin
                     FROM t_user u LEFT JOIN t_legacy_archive_number h
                       ON h.object_kind='PERSON' AND h.old_no='ADMIN' AND h.object_id=u.id
                     ORDER BY u.id
                     """)) {
            while (rows.next()) {
                long id = rows.getLong("id");
                String number = rows.getString("user_no");
                records.put(id, new Person(number, rows.getString("display_name"), rows.getBoolean("is_system_admin"),
                        rows.getObject("original_admin") != null));
                used.put(number.toLowerCase(Locale.ROOT), id);
            }
        }

        try (var update = connection.prepareStatement("""
                UPDATE t_user SET user_no=?, version=version+1 WHERE id=?
                """)) {
            for (var entry : records.entrySet()) {
                var person = entry.getValue();
                if (person.administrator() && !person.originalAdmin()) continue;
                long id = entry.getKey();
                String target = person.originalAdmin() ? "admin" : pinyin(person, id, used);
                if (target.equals(person.number())) continue;
                update.setString(1, target);
                update.setLong(2, id);
                update.executeUpdate();
                used.put(target.toLowerCase(Locale.ROOT), id);
            }
        }
    }

    private static String pinyin(Person person, long id, Map<String, Long> used) {
        return PersonLoginName.allocate(person.name(), candidate -> {
            Long owner = used.get(candidate);
            return owner != null && owner != id;
        });
    }

    private record Person(String number, String name, boolean administrator, boolean originalAdmin) {
    }
}
