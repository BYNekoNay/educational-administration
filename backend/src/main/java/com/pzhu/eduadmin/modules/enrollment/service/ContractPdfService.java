package com.pzhu.eduadmin.modules.enrollment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.common.QueryConditions;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.statistics.entity.Organization;
import com.pzhu.eduadmin.modules.statistics.mapper.OrganizationMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 电子合同签署归档 PDF 生成。
 *
 * <p>使用内嵌的思源黑体子集（resources/fonts/NotoSansSC-Regular.ttf），
 * 不依赖服务器系统字体，保证生产/本地输出一致。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractPdfService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String FONT_RESOURCE = "fonts/NotoSansSC-Regular.ttf";

    private final EnrollmentMapper enrollmentMapper;
    private final StudentMapper studentMapper;
    private final CourseMapper courseMapper;
    private final ClassGroupMapper classGroupMapper;
    private final OrganizationMapper organizationMapper;
    private final EntityNameResolver nameResolver;

    /** 实付套餐金额/课时来源；可选以兼容既有单测构造。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PaymentRecordMapper paymentRecordMapper;

    /** 生成合同签署归档 PDF 字节。 */
    public byte[] generate(EnrollmentContract contract) {
        Enrollment enrollment = enrollmentMapper.selectById(contract.getEnrollmentId());
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在，无法生成合同 PDF");
        }
        Student student = studentMapper.selectById(enrollment.getStudentId());
        Course course = courseMapper.selectByIdIncludeDeleted(enrollment.getCourseId());
        ClassGroup classGroup = enrollment.getClassId() != null
                ? classGroupMapper.selectById(enrollment.getClassId()) : null;
        Organization org = firstOrganization();

        String orgName = org != null && org.getOrgName() != null ? org.getOrgName() : "艺培通";
        String studentName = student != null ? student.getName() : nameResolver.getStudentName(enrollment.getStudentId());
        String courseName = course != null ? course.getName() : nameResolver.getCourseName(enrollment.getCourseId());
        String className = classGroup != null ? classGroup.getClassName() : "-";
        // 优先使用本报名有效缴费记录的实付金额与实购课时；无缴费记录时回落到课程目录价/标准课时
        BigDecimal paidAmount = null;
        BigDecimal paidLessons = null;
        if (paymentRecordMapper != null) {
            try {
                List<PaymentRecord> payments = paymentRecordMapper.selectList(
                        new LambdaQueryWrapper<PaymentRecord>()
                                .eq(PaymentRecord::getEnrollmentId, enrollment.getId())
                                .and(QueryConditions.validPayment()));
                if (payments != null) {
                    for (PaymentRecord p : payments) {
                        if (p.getAmount() != null) {
                            paidAmount = (paidAmount == null ? BigDecimal.ZERO : paidAmount).add(p.getAmount());
                        }
                        if (p.getLessonCount() != null) {
                            paidLessons = (paidLessons == null ? BigDecimal.ZERO : paidLessons).add(p.getLessonCount());
                        }
                    }
                }
            } catch (Exception ignored) {
                // 缴费查询异常时回落到课程目录口径，不阻断合同归档
            }
        }
        String lessonCount;
        if (paidLessons != null && paidLessons.signum() > 0) {
            lessonCount = paidLessons.stripTrailingZeros().toPlainString();
        } else {
            lessonCount = course != null && course.getTotalLessons() != null
                    ? String.valueOf(course.getTotalLessons()) : "-";
        }
        String amount;
        if (paidAmount != null && paidAmount.signum() > 0) {
            amount = "￥" + paidAmount.setScale(2, RoundingMode.HALF_UP);
        } else {
            amount = course != null && course.getPrice() != null
                    ? "￥" + course.getPrice().setScale(2, RoundingMode.HALF_UP) : "-";
        }

        List<String> lines = new ArrayList<>();
        lines.add("机构名称：" + orgName);
        lines.add("合同编号：HT-" + contract.getId() + "    合同版本：" + safe(contract.getContractVersion(), "v1.0"));
        lines.add("");
        lines.add("学员姓名：" + safe(studentName, "-"));
        lines.add("课程名称：" + safe(courseName, "-"));
        lines.add("所属班级：" + safe(className, "-"));
        lines.add("实付课时：" + lessonCount + " 课时");
        lines.add("实付金额：" + amount);
        lines.add("");
        lines.add("一、服务条款");
        lines.add("1. 家长确认已完整阅读并同意本机构课程服务协议、退费规则及课堂管理制度。");
        lines.add("2. 课程课时自缴费之日起生效，具体上课时间以机构排课通知为准。");
        lines.add("3. 学员请假、调课、补课及退费均按机构现行制度办理，家长可通过家长端自助查询。");
        lines.add("4. 本合同自家长在线签署之日起生效，与本机构留存的纸质文本具有同等法律效力。");
        lines.add("5. 双方对合同内容发生争议时，应友好协商解决；协商不成的，按机构所在地法律处理。");
        lines.add("");
        lines.add("二、电子签署信息");
        lines.add("签署人：" + safe(contract.getSignerName(), "-") + "（家长账号 ID：" + safeId(contract.getSignerId()) + "）");
        lines.add("签署时间：" + (contract.getSignedTime() != null ? contract.getSignedTime().format(TIME_FORMAT) : "-"));
        lines.add("签署 IP：" + safe(contract.getSignIp(), "-"));
        lines.add("签署方式：家长端在线阅读并签署");
        lines.add("");
        lines.add("本文件由教务管理系统依据电子签署记录自动生成，可作为报名合同归档凭证。");

        return render(orgName, contract, lines);
    }

    private byte[] render(String orgName, EnrollmentContract contract, List<String> lines) {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream();
             InputStream fontStream = openFont()) {
            PDType0Font font = PDType0Font.load(document, fontStream);
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            float margin = 56f;
            float width = page.getMediaBox().getWidth() - margin * 2;
            float y = page.getMediaBox().getHeight() - margin;
            PDPageContentStream stream = new PDPageContentStream(document, page);
            try {
                for (String titleLine : wrap(font, 20, width, orgName)) {
                    y = writeText(stream, font, 20, 26, margin, y, width, titleLine, true);
                }
                y = writeText(stream, font, 16, 24, margin, y, width, "电子报名合同", true);
                y -= 6;

                for (String line : lines) {
                    if (line.isEmpty()) {
                        y -= 8;
                        continue;
                    }
                    for (String wrapped : wrap(font, 11, width, line)) {
                        if (y < margin + 30) {
                            stream.close();
                            PDPage next = new PDPage(PDRectangle.A4);
                            document.addPage(next);
                            stream = new PDPageContentStream(document, next);
                            y = next.getMediaBox().getHeight() - margin;
                        }
                        y = writeText(stream, font, 11, 18, margin, y, width, wrapped, false);
                    }
                }
            } finally {
                try {
                    stream.close();
                } catch (Exception ignored) {
                    // 已关闭时忽略
                }
            }
            document.save(out);
            return out.toByteArray();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("生成合同 PDF 失败，contractId={}", contract.getId(), e);
            throw new BusinessException(500, "合同 PDF 生成失败");
        }
    }

    private InputStream openFont() {
        ClassPathResource resource = new ClassPathResource(FONT_RESOURCE);
        try {
            if (resource.exists()) {
                return resource.getInputStream();
            }
        } catch (Exception ignored) {
            // 继续尝试系统字体
        }
        // 兜底：开发机常见字体（生产环境已内嵌字体，不会走到这里）
        for (String candidate : List.of(
                "C:/Windows/Fonts/simhei.ttf",
                "/usr/share/fonts/truetype/wqy/wqy-microhei.ttf")) {
            try {
                Path path = Path.of(candidate);
                if (Files.isRegularFile(path)) {
                    return Files.newInputStream(path);
                }
            } catch (Exception ignored) {
                // 尝试下一个
            }
        }
        throw new BusinessException(500, "合同 PDF 字体缺失，无法生成");
    }

    private float writeText(PDPageContentStream stream, PDType0Font font, float fontSize, float leading,
                            float x, float y, float width, String text, boolean boldCenter) throws Exception {
        text = sanitize(font, text);
        stream.beginText();
        stream.setFont(font, fontSize);
        float textWidth = font.getStringWidth(text) / 1000 * fontSize;
        float startX = boldCenter ? x + Math.max(0, (width - textWidth) / 2) : x;
        stream.newLineAtOffset(startX, y - fontSize);
        stream.showText(text);
        stream.endText();
        return y - leading;
    }

    private List<String> wrap(PDType0Font font, float fontSize, float maxWidth, String text) throws Exception {
        text = sanitize(font, text);
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int cp : text.codePoints().toArray()) {
            String c = new String(Character.toChars(cp));
            String candidate = current.toString() + c;
            float w = font.getStringWidth(candidate) / 1000 * fontSize;
            if (w > maxWidth && current.length() > 0) {
                result.add(current.toString());
                current.setLength(0);
            }
            current.append(c);
        }
        if (current.length() > 0) {
            result.add(current.toString());
        }
        if (result.isEmpty()) {
            result.add("");
        }
        return result;
    }

    /** 字体子集不含的生僻字替换为 ?，避免 PDFBox 因缺字形中断整个签署。 */
    private String sanitize(PDType0Font font, String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.length());
        for (int cp : text.codePoints().toArray()) {
            String c = new String(Character.toChars(cp));
            try {
                font.getStringWidth(c);
                sb.append(c);
            } catch (Exception ignored) {
                sb.append('?');
            }
        }
        return sb.toString();
    }

    private Organization firstOrganization() {        List<Organization> list = organizationMapper.selectList(
                new LambdaQueryWrapper<Organization>().orderByAsc(Organization::getId));
        return list.isEmpty() ? null : list.get(0);
    }

    private String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String safeId(Long value) {
        return value == null ? "-" : String.valueOf(value);
    }
}
