package com.pzhu.eduadmin.modules.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 系统业务参数（V27）。 */
@Data
@TableName("sys_config")
public class SysConfig {

    @TableId(value = "config_key", type = IdType.INPUT)
    private String configKey;

    private String configValue;

    /** INT/DECIMAL/BOOLEAN/STRING */
    private String valueType;

    private String groupCode;

    private String description;

    /** 1-可在线编辑，0-只读 */
    private Integer editable;

    private Long operatorId;

    private LocalDateTime updateTime;
}
