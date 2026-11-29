package com.prdmanage.module.system;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.SystemDtos.Dictionary;
import com.prdmanage.module.system.SystemDtos.DictionaryWrite;
import com.prdmanage.module.system.SystemDtos.Item;
import com.prdmanage.module.system.SystemDtos.ItemWrite;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class DictionaryMapper {

    private static final String DICTIONARY_FIELDS = "id,dict_code,name,status,description,version,create_time,update_time";
    private static final String ITEM_FIELDS = "id,dictionary_id,item_code,label,status,sort_order,version,create_time,update_time";
    private static final String DICTIONARY_FILTER = """
             FROM t_dictionary WHERE (dict_code LIKE UPPER(:pattern) ESCAPE '!' OR name LIKE :pattern ESCAPE '!')
                AND (:status IS NULL OR status=:status)
            """;
    private static final String ITEM_FILTER = """
             FROM t_dictionary_item WHERE dictionary_id=:dictionaryId
                AND (item_code LIKE UPPER(:pattern) ESCAPE '!' OR label LIKE :pattern ESCAPE '!')
                AND (:status IS NULL OR status=:status)
            """;
    private final JdbcClient jdbc;

    DictionaryMapper(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Dictionary> get(long id) {
        return select(id).query(Dictionary.class).optional();
    }

    Optional<Dictionary> lock(long id) {
        return jdbc.sql("SELECT " + DICTIONARY_FIELDS + " FROM t_dictionary WHERE id=:id FOR UPDATE")
                .param("id", id).query(Dictionary.class).optional();
    }

    Optional<Item> item(long dictionaryId, long itemId) {
        return jdbc.sql("SELECT " + ITEM_FIELDS + " FROM t_dictionary_item WHERE dictionary_id=:dictionaryId AND id=:id")
                .param("dictionaryId", dictionaryId).param("id", itemId).query(Item.class).optional();
    }

    PageResult<Dictionary> list(String pattern, String status, SystemChecks.Page page) {
        int total = filters(jdbc.sql("SELECT COUNT(*)" + DICTIONARY_FILTER), pattern, status)
                .query(Integer.class).single();
        var rows = filters(jdbc.sql("SELECT " + DICTIONARY_FIELDS + DICTIONARY_FILTER
                        + " ORDER BY update_time DESC,id DESC LIMIT :size OFFSET :start"), pattern, status)
                .param("size", page.size()).param("start", page.offset()).query(Dictionary.class).list();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    PageResult<Item> items(long dictionaryId, String pattern, String status, SystemChecks.Page page) {
        int total = filters(jdbc.sql("SELECT COUNT(*)" + ITEM_FILTER), pattern, status)
                .param("dictionaryId", dictionaryId).query(Integer.class).single();
        var rows = filters(jdbc.sql("SELECT " + ITEM_FIELDS + ITEM_FILTER
                        + " ORDER BY sort_order,id LIMIT :size OFFSET :start"), pattern, status)
                .param("dictionaryId", dictionaryId).param("size", page.size())
                .param("start", page.offset()).query(Item.class).list();
        return new PageResult<>(rows, total, page.number(), page.size());
    }

    List<Item> options(String code) {
        return jdbc.sql("""
                SELECT i.id,i.dictionary_id,i.item_code,i.label,i.status,i.sort_order,i.version,i.create_time,i.update_time
                FROM t_dictionary d JOIN t_dictionary_item i ON i.dictionary_id=d.id
                WHERE d.dict_code=:code AND d.status='ACTIVE' AND i.status='ACTIVE'
                ORDER BY i.sort_order,i.id
                """).param("code", code).query(Item.class).list();
    }

    long insert(DictionaryWrite data, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        dictionaryValues(jdbc.sql("""
                INSERT INTO t_dictionary(dict_code,name,status,description,create_time,update_time)
                VALUES (:code,:name,:status,:description,:now,:now)
                """), data, now).update(keys, "id");
        return keys.getKey().longValue();
    }

    void update(long id, DictionaryWrite data, LocalDateTime now) {
        dictionaryValues(jdbc.sql("""
                UPDATE t_dictionary SET dict_code=:code,name=:name,status=:status,description=:description,
                    version=version+1,update_time=:now WHERE id=:id
                """), data, now).param("id", id).update();
    }

    long insertItem(long dictionaryId, ItemWrite data, LocalDateTime now) {
        var keys = new GeneratedKeyHolder();
        itemValues(jdbc.sql("""
                INSERT INTO t_dictionary_item(dictionary_id,item_code,label,status,sort_order,create_time,update_time)
                VALUES (:dictionaryId,:code,:label,:status,:sort,:now,:now)
                """), data, now).param("dictionaryId", dictionaryId).update(keys, "id");
        return keys.getKey().longValue();
    }

    void updateItem(long dictionaryId, long itemId, ItemWrite data, LocalDateTime now) {
        itemValues(jdbc.sql("""
                UPDATE t_dictionary_item SET item_code=:code,label=:label,status=:status,sort_order=:sort,
                    version=version+1,update_time=:now WHERE dictionary_id=:dictionaryId AND id=:id
                """), data, now).param("dictionaryId", dictionaryId).param("id", itemId).update();
    }

    private JdbcClient.StatementSpec select(long id) {
        return jdbc.sql("SELECT " + DICTIONARY_FIELDS + " FROM t_dictionary WHERE id=:id").param("id", id);
    }

    private JdbcClient.StatementSpec filters(JdbcClient.StatementSpec statement, String pattern, String status) {
        return statement.param("pattern", pattern).param("status", status);
    }

    private JdbcClient.StatementSpec dictionaryValues(JdbcClient.StatementSpec statement, DictionaryWrite data,
                                                       LocalDateTime now) {
        return statement.param("code", SystemChecks.code(data.dictCode(), "dictCode")).param("name", data.name().strip())
                .param("status", SystemChecks.status(data.status()))
                .param("description", SystemChecks.text(data.description())).param("now", now);
    }

    private JdbcClient.StatementSpec itemValues(JdbcClient.StatementSpec statement, ItemWrite data, LocalDateTime now) {
        return statement.param("code", SystemChecks.code(data.itemCode(), "itemCode")).param("label", data.label().strip())
                .param("status", SystemChecks.status(data.status()))
                .param("sort", data.sortOrder() == null ? 0 : data.sortOrder()).param("now", now);
    }
}
