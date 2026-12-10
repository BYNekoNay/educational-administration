package com.pzhu.eduadmin.modules.system.service;

import com.pzhu.eduadmin.modules.system.entity.SysConfig;

import java.math.BigDecimal;
import java.util.List;

public interface SysConfigService {

    List<SysConfig> listAll();

    int getInt(String key, int defaultValue);

    long getLong(String key, long defaultValue);

    BigDecimal getDecimal(String key, BigDecimal defaultValue);

    String getString(String key, String defaultValue);

    boolean getBoolean(String key, boolean defaultValue);

    SysConfig updateValue(String key, String value, Long operatorId);
}
