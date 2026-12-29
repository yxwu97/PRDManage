package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.access.TargetType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/device-models")
class DeviceController {

    private final DeviceService devices;
    private final CatalogLinks links;

    DeviceController(DeviceService devices, CatalogLinks links) {
        this.devices = devices;
        this.links = links;
    }

    @GetMapping
    Result<PageResult<Device>> list(@AuthenticationPrincipal CurrentUser actor, @Valid @ModelAttribute DeviceFilters filters,
                                   @RequestParam(required = false) String sort,
                                   @RequestParam(defaultValue = "1") int pageNum,
                                   @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(devices.list(actor, filters, sort, pageNum, pageSize));
    }

    @GetMapping("/{id}")
    Result<Device> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(devices.detail(actor, id));
    }

    @PostMapping
    Result<Device> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody DeviceWrite data) {
        return Result.ok(devices.create(actor, data));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id:[0-9]+}")
    Result<Device> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                          @Valid @RequestBody DeviceWrite data) {
        return Result.ok(devices.update(actor, id, data));
    }

    @GetMapping("/{id}/images")
    Result<List<Image>> images(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(devices.images(actor, id));
    }

    @PostMapping("/{id}/images")
    Result<Image> image(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                        @Valid @RequestBody AddImage data) {
        return Result.ok(devices.addImage(actor, id, data));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/images/{imageId}")
    Result<Image> order(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                        @PathVariable @Positive long imageId, @Valid @RequestBody SortImage data) {
        return Result.ok(devices.sortImage(actor, id, imageId, data));
    }

    @DeleteMapping("/{id}/images/{imageId}")
    Result<Device> remove(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                           @PathVariable @Positive long imageId, @RequestParam @PositiveOrZero long version) {
        return Result.ok(devices.removeImage(actor, id, imageId, version));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/thumbnail")
    Result<Device> thumbnail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                              @Valid @RequestBody Thumbnail data) {
        return Result.ok(devices.thumbnail(actor, id, data));
    }

    @GetMapping("/{id}/compatibility")
    Result<List<Compatibility>> compatibility(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(devices.compatibility(actor, id));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/compatibility/{softwareVersionId}")
    Result<List<Compatibility>> setCompatibility(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
            @PathVariable @Positive long softwareVersionId, @Valid @RequestBody CompatibilityWrite data) {
        return Result.ok(devices.setCompatibility(actor, id, softwareVersionId, data));
    }

    @DeleteMapping("/{id}/compatibility/{softwareVersionId}")
    Result<List<Compatibility>> removeCompatibility(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                                    @PathVariable @Positive long softwareVersionId) {
        return Result.ok(devices.removeCompatibility(actor, id, softwareVersionId));
    }

    @GetMapping("/{id}/issues")
    Result<PageResult<IssueLink>> issues(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                       @RequestParam(defaultValue = "1") int pageNum,
                                       @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(links.issues(actor, TargetType.DEVICE_MODEL, id, pageNum, pageSize));
    }

    @GetMapping("/{id}/installed-devices")
    Result<PageResult<InstalledDevice>> installed(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                                 @RequestParam(defaultValue = "1") int pageNum,
                                                 @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(links.installed(actor, id, pageNum, pageSize));
    }
}
