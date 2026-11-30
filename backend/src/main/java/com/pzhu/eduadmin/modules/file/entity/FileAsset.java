package com.pzhu.eduadmin.modules.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 受保护文件归属（V20） */
@Data
@TableName("file_asset")
public class FileAsset {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 落盘文件名（32 位 hex + 扩展名），与 /api/files/{name} 的 name 一致 */
    private String storedName;

    private String originalName;

    private String contentType;

    private Long fileSize;

    /** 上传人用户ID */
    private Long ownerUserId;

    /** HOMEWORK_SUBMISSION / EXAM_CERTIFICATE / CLASS_MOMENT */
    private String bizType;

    private Long bizId;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    private Integer isDeleted;
}
