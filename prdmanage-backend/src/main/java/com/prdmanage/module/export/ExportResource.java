package com.prdmanage.module.export;

import java.util.Arrays;

public enum ExportResource {
    RD_PROJECTS("rd-projects"),
    TASKS("tasks"),
    ISSUES("issues"),
    PRESALES_SUPPORTS("presales-supports"),
    INTEGRATION_PROJECTS("integration-projects"),
    PRODUCTS("products"),
    DEVICE_MODELS("device-models"),
    ROLES("roles"),
    ROLE_PERMISSIONS("role-permissions"),
    PERFORMANCE("performance");

    private final String path;

    ExportResource(String path) {
        this.path = path;
    }

    public String path() {
        return path;
    }

    public static ExportResource fromPath(String path) {
        return Arrays.stream(values()).filter(resource -> resource.path.equals(path)).findFirst().orElse(null);
    }
}
