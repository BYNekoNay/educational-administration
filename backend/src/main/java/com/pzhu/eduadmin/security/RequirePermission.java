package com.pzhu.eduadmin.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 细粒度权限码校验（在 {@link RequireRole} 基础上追加约束，取交集）。
 *
 * <p>语义：{@code value} 数组中任一权限码命中即通过（OR）。
 * SUPER_ADMIN 直接放行，与前端 {@code hasPermission} 保持一致。
 *
 * <p>仅供"写操作与敏感读"使用；普通 GET/选项接口不要加，
 * 避免跨页面复用时误伤（例如财务页调教务下拉）。
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequirePermission {

    /** 允许访问所需的任一权限码，例如 {"menu:payment"} */
    String[] value();
}
