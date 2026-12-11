package com.pzhu.eduadmin.modules.user.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 教师公开档案编辑请求（管理端）。
 * <p>仅允许编辑展示类档案字段，姓名/账号/手机等账号信息走用户管理，
 * 避免教师管理页越权改动登录凭据相关信息。
 */
@Data
public class TeacherProfileUpdateRequest {

    @Size(max = 1000, message = "简介不能超过 1000 字")
    private String bio;

    /** 头像地址（/api/files/xxx），为空表示清除头像 */
    @Size(max = 255, message = "头像地址过长")
    private String avatarUrl;

    @Min(value = 0, message = "教龄不能为负数")
    @Max(value = 80, message = "教龄不能超过 80 年")
    private Integer years;

    @Size(max = 100, message = "学历不能超过 100 字")
    private String education;

    @Size(max = 200, message = "资质不能超过 200 字")
    private String qualification;

    @Size(max = 500, message = "教学风格不能超过 500 字")
    private String style;

    @Size(max = 500, message = "荣誉不能超过 500 字")
    private String honors;

    /** 是否对外展示（null 视为不展示） */
    private Boolean publicVisible;
}
