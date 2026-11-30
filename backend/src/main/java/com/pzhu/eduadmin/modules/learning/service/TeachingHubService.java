package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.learning.dto.TeachingHomeworkVO;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;

public interface TeachingHubService {

    Page<TeachingHomeworkVO> pageHomeworks(int pageNum, int pageSize, Long classId, Long courseId,
                                           Long teacherId, String keyword);

    Page<ClassMoment> pageMoments(int pageNum, int pageSize, Long classId, Long teacherId, Integer status);

    void hideMoment(Long id, Long operatorId);

    Page<StudentGrowthReport> pageGrowthReports(int pageNum, int pageSize, Integer status,
                                                Integer periodType, Long studentId, String keyword);
}
