package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.file.service.FileAssetService;
import com.pzhu.eduadmin.modules.learning.entity.LearningRecord;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.LearningRecordMapper;
import com.pzhu.eduadmin.modules.learning.service.LearningServiceImpl;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 学情批量写入（V24 N+1 顺修）单元测试。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("学情批量写入防重")
class LearningBatchRecordsTest {

    @Mock private HomeworkMapper homeworkMapper;
    @Mock private LearningRecordMapper learningRecordMapper;
    @Mock private AttendanceMapper attendanceMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper classGroupMapper;
    @Mock private FileAssetService fileAssetService;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, LearningRecord.class);
    }

    private LearningServiceImpl service() {
        return new LearningServiceImpl(homeworkMapper, learningRecordMapper, attendanceMapper,
                scheduleLessonMapper, classStudentMapper, classGroupMapper, fileAssetService);
    }

    private LearningRecord record(Long lessonId, Long studentId) {
        LearningRecord r = new LearningRecord();
        r.setLessonId(lessonId);
        r.setStudentId(studentId);
        r.setTeacherComment("点评");
        return r;
    }

    @Test
    @DisplayName("批量防重：一次 IN 查询 + 批内去重 + 单次 batchInsert")
    void batchCreate_dedupesAndSingleQuery() {
        LearningRecord existing = record(1L, 2L);
        when(learningRecordMapper.selectList(any())).thenReturn(List.of(existing));
        when(learningRecordMapper.batchInsert(anyList())).thenReturn(2);

        List<LearningRecord> result = service().batchCreateRecords(List.of(
                record(1L, 1L), record(1L, 1L), record(1L, 2L), record(1L, 3L)));

        assertThat(result).hasSize(2);
        verify(learningRecordMapper).selectList(any());
        verify(learningRecordMapper, never()).selectCount(any());
        verify(learningRecordMapper, never()).insert(any(LearningRecord.class));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LearningRecord>> captor = ArgumentCaptor.forClass(List.class);
        verify(learningRecordMapper).batchInsert(captor.capture());
        assertThat(captor.getValue()).extracting(LearningRecord::getStudentId)
                .containsExactly(1L, 3L);
    }

    @Test
    @DisplayName("批量插入并发冲突：逐条兜底写入")
    void batchCreate_fallbackOnDuplicateKey() {
        when(learningRecordMapper.selectList(any())).thenReturn(List.of());
        when(learningRecordMapper.batchInsert(anyList()))
                .thenThrow(new DuplicateKeyException("duplicate"));
        when(learningRecordMapper.insert(any(LearningRecord.class))).thenReturn(1);

        List<LearningRecord> result = service().batchCreateRecords(List.of(
                record(1L, 1L), record(1L, 2L)));

        assertThat(result).hasSize(2);
        verify(learningRecordMapper, times(2)).insert(any(LearningRecord.class));
    }
}
