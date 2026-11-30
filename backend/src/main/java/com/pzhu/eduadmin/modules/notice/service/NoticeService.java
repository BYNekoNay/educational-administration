package com.pzhu.eduadmin.modules.notice.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.notice.entity.Notice;

public interface NoticeService {

    Page<Notice> page(int pageNum, int pageSize, String keyword, String sortField, String sortOrder);

    /** 教师端公告：ALL/TEACHER、已到发布时间、定向给本人或全体 */
    Page<Notice> pageForTeacher(Long userId, int pageNum, int pageSize);

    Notice getById(Long id);

    Notice create(Notice notice);

    Notice update(Notice notice);

    boolean delete(Long id);
}
