package com.prdmanage.config;

import com.prdmanage.module.access.ModulePermissionInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class WebAuthorizationConfiguration implements WebMvcConfigurer {

    private final ModulePermissionInterceptor permissions;

    WebAuthorizationConfiguration(ModulePermissionInterceptor permissions) {
        this.permissions = permissions;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(permissions).addPathPatterns("/api/**");
    }
}
