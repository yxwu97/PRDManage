package com.prdmanage.module.integration;

import static com.prdmanage.module.integration.IntegrationTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/integration-projects/{projectId}")
class IntegrationRecordsController {
    private final IntegrationContactService contacts;
    private final InstalledDeviceService devices;

    IntegrationRecordsController(IntegrationContactService contacts, InstalledDeviceService devices) {
        this.contacts = contacts;
        this.devices = devices;
    }

    @GetMapping("/contacts")
    Result<PageResult<Contact>> contacts(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                        @RequestParam(defaultValue="1") int pageNum,
                                        @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(contacts.list(actor, projectId, pageNum, pageSize));
    }

    @GetMapping("/contacts/{id}")
    Result<Contact> contact(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                            @PathVariable @Positive long id) {
        return Result.ok(contacts.detail(actor, projectId, id));
    }

    @PostMapping("/contacts")
    Result<Contact> createContact(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                  @Valid @RequestBody ContactWrite data) {
        return Result.ok(contacts.create(actor, projectId, data));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/contacts/{id}")
    Result<Contact> updateContact(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                  @PathVariable @Positive long id, @Valid @RequestBody ContactWrite data) {
        return Result.ok(contacts.update(actor, projectId, id, data));
    }

    @DeleteMapping("/contacts/{id}")
    Result<Void> deleteContact(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                               @PathVariable @Positive long id, @RequestParam @PositiveOrZero long version) {
        contacts.delete(actor, projectId, id, version);
        return Result.ok(null);
    }

    @GetMapping("/installed-devices")
    Result<PageResult<InstalledDevice>> devices(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                               @Valid @ModelAttribute DeviceFilter filter,
                                               @RequestParam(required=false) String sort, @RequestParam(defaultValue="1") int pageNum,
                                               @RequestParam(defaultValue="10") int pageSize) {
        return Result.ok(devices.list(actor, projectId, filter, sort, pageNum, pageSize));
    }

    @GetMapping("/installed-devices/{id}")
    Result<InstalledDevice> device(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                  @PathVariable @Positive long id) {
        return Result.ok(devices.detail(actor, projectId, id));
    }

    @PostMapping("/installed-devices")
    Result<InstalledDevice> createDevice(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                        @Valid @RequestBody DeviceWrite data) {
        return Result.ok(devices.create(actor, projectId, data));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/installed-devices/{id}")
    Result<InstalledDevice> updateDevice(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                        @PathVariable @Positive long id, @Valid @RequestBody DeviceWrite data) {
        return Result.ok(devices.update(actor, projectId, id, data));
    }

    @DeleteMapping("/installed-devices/{id}")
    Result<Void> deleteDevice(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                              @PathVariable @Positive long id, @RequestParam @PositiveOrZero long version) {
        devices.delete(actor, projectId, id, version);
        return Result.ok(null);
    }
}
