package com.prdmanage.module.system;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.system.SystemDtos.Dictionary;
import com.prdmanage.module.system.SystemDtos.DictionaryWrite;
import com.prdmanage.module.system.SystemDtos.Item;
import com.prdmanage.module.system.SystemDtos.ItemWrite;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DictionaryService {

    private static final Set<String> BUILT_INS = Set.of(
            "RD_TASK_PRIORITY", "ISSUE_PRIORITY", "ISSUE_IMPORTANCE", "ISSUE_URGENCY", "ISSUE_PRODUCT_MODULE");
    private final DictionaryMapper mapper;
    private final BusinessClock clock;
    private final OperationAudit audit;

    DictionaryService(DictionaryMapper mapper, BusinessClock clock, OperationAudit audit) {
        this.mapper = mapper;
        this.clock = clock;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PageResult<Dictionary> list(String q, String status, int page, int size) {
        return mapper.list(SystemChecks.pattern(q), optionalStatus(status), SystemChecks.page(page, size));
    }

    public Dictionary get(long id) {
        return mapper.get(id).orElseThrow(SystemChecks::notFound);
    }

    public List<Item> options(String code) {
        return mapper.options(SystemChecks.code(code, "dictCode"));
    }

    @Transactional
    public Dictionary create(DictionaryWrite data, long actor) {
        long id = mapper.insert(data, clock.utcDateTime());
        audit.record(actor, "DICTIONARY", id, "CREATE");
        return get(id);
    }

    @Transactional
    public Dictionary update(long id, DictionaryWrite data, long actor) {
        var current = lock(id);
        SystemChecks.version(current.version(), data.version());
        if (BUILT_INS.contains(current.dictCode())
                && !current.dictCode().equals(SystemChecks.code(data.dictCode(), "dictCode"))) {
            throw SystemChecks.field("dictCode", "内置字典编号不能修改");
        }
        mapper.update(id, data, clock.utcDateTime());
        audit.record(actor, "DICTIONARY", id, "UPDATE");
        return get(id);
    }

    @Transactional(readOnly = true)
    public PageResult<Item> items(long id, String q, String status, int page, int size) {
        get(id);
        return mapper.items(id, SystemChecks.pattern(q), optionalStatus(status), SystemChecks.page(page, size));
    }

    public Item item(long id, long itemId) {
        return mapper.item(id, itemId).orElseThrow(SystemChecks::notFound);
    }

    @Transactional
    public Item createItem(long dictionaryId, ItemWrite data, long actor) {
        lock(dictionaryId);
        long itemId = mapper.insertItem(dictionaryId, data, clock.utcDateTime());
        audit.record(actor, "DICTIONARY_ITEM", itemId, "CREATE");
        return item(dictionaryId, itemId);
    }

    @Transactional
    public Item updateItem(long dictionaryId, long itemId, ItemWrite data, long actor) {
        lock(dictionaryId);
        Item current = item(dictionaryId, itemId);
        SystemChecks.version(current.version(), data.version());
        mapper.updateItem(dictionaryId, itemId, data, clock.utcDateTime());
        audit.record(actor, "DICTIONARY_ITEM", itemId, "UPDATE");
        return item(dictionaryId, itemId);
    }

    private Dictionary lock(long id) {
        return mapper.lock(id).orElseThrow(SystemChecks::notFound);
    }

    private String optionalStatus(String status) {
        return status == null ? null : SystemChecks.status(status);
    }
}
