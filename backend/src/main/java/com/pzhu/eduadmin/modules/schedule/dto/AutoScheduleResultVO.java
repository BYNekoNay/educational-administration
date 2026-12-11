package com.pzhu.eduadmin.modules.schedule.dto;

import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 智能排课结果：生成课次 + 每条课次的排课依据（可解释）。
 *
 * <p>批量排课 {@code /schedules/batch} 不返回该结构：批量接口是「全成或全败」，
 * 冲突时整批回滚并返回原因，不存在逐条跳过。</p>
 */
@Data
public class AutoScheduleResultVO {

    /** 请求生成的课次数 */
    private int requestedCount;

    /** 实际生成的课次数 */
    private int generatedCount;

    /** 逐条生成结果（含排课依据） */
    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {

        private ScheduleLesson lesson;

        /** 排课依据：容量最省教室 / 避开 N 个冲突 / 教师单日上限顺延 */
        private String reason;

        public static Item of(ScheduleLesson lesson, String reason) {
            Item item = new Item();
            item.setLesson(lesson);
            item.setReason(reason);
            return item;
        }
    }
}
