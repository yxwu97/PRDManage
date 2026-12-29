package com.prdmanage.module.access;

import java.lang.annotation.*;

/** Preserves EDIT semantics when an existing update is transported by POST. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface UpdateAction {}
