package com.prdmanage.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RedisKeys {

    private final String prefix;

    public RedisKeys(@Value("${prdmanage.redis-prefix}") String prefix) {
        if (!prefix.matches("[A-Za-z0-9._-]+(?::[A-Za-z0-9._-]+)*:")) {
            throw new IllegalArgumentException("Redis 命名空间须为非空前缀并以冒号结尾");
        }
        this.prefix = prefix;
    }

    public String key(String suffix) {
        return prefix + suffix;
    }
}
