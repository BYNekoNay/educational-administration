package com.pzhu.eduadmin.modules.user.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 家长可见的教师公开档案。
 * <p>只包含公开字段，绝不返回手机号、账号、薪资、离职日等内部信息。
 */
@Data
public class ParentTeacherProfileVO {

    private Long id;

    private String realName;

    private String avatarUrl;

    /** 教龄（年），未填写为 null */
    private Integer teachingYears;

    /** 学历 */
    private String education;

    /** 资质/证书 */
    private String qualification;

    /** 擅长课程名称 */
    private List<String> specialties = new ArrayList<>();

    /** 教学风格 */
    private String teachingStyle;

    /** 荣誉 */
    private String honors;

    /** 简介 */
    private String bio;
}
