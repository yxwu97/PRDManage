package com.prdmanage.module.system;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.SystemDtos.Dictionary;
import com.prdmanage.module.system.SystemDtos.DictionaryWrite;
import com.prdmanage.module.system.SystemDtos.Item;
import com.prdmanage.module.system.SystemDtos.ItemWrite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/dictionaries")
class DictionaryController {

    private final DictionaryService service;

    DictionaryController(DictionaryService service) {
        this.service = service;
    }

    @GetMapping
    Result<PageResult<Dictionary>> list(@RequestParam(required = false) @Size(max = 120) String q,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(defaultValue = "1") int pageNum,
                                       @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.list(q, status, pageNum, pageSize));
    }

    @GetMapping("/options")
    Result<List<Item>> options(@RequestParam @NotBlank @Size(max = 64) String dictCode) {
        return Result.ok(service.options(dictCode));
    }

    @GetMapping("/{id}")
    Result<Dictionary> get(@PathVariable @Positive long id) {
        return Result.ok(service.get(id));
    }

    @PostMapping
    Result<Dictionary> create(@Valid @RequestBody DictionaryWrite data, @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.create(data, actor.id()));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}")
    Result<Dictionary> update(@PathVariable @Positive long id, @Valid @RequestBody DictionaryWrite data,
                              @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.update(id, data, actor.id()));
    }

    @GetMapping("/{id}/items")
    Result<PageResult<Item>> items(@PathVariable @Positive long id,
                                  @RequestParam(required = false) @Size(max = 120) String q,
                                  @RequestParam(required = false) String status,
                                  @RequestParam(defaultValue = "1") int pageNum,
                                  @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.items(id, q, status, pageNum, pageSize));
    }

    @GetMapping("/{id}/items/{itemId}")
    Result<Item> item(@PathVariable @Positive long id, @PathVariable @Positive long itemId) {
        return Result.ok(service.item(id, itemId));
    }

    @PostMapping("/{id}/items")
    Result<Item> createItem(@PathVariable @Positive long id, @Valid @RequestBody ItemWrite data,
                            @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.createItem(id, data, actor.id()));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/items/{itemId}")
    Result<Item> updateItem(@PathVariable @Positive long id, @PathVariable @Positive long itemId,
                            @Valid @RequestBody ItemWrite data, @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.updateItem(id, itemId, data, actor.id()));
    }
}
