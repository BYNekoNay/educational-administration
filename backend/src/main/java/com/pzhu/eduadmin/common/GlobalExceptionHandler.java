package com.pzhu.eduadmin.common;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import com.pzhu.eduadmin.observability.BusinessMetrics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;

/**
 * 全局异常处理：将各类异常统一转换为 Result 响应，提供用户可读的中文提示。
 *
 * <p>HTTP 状态码与业务码保持一致（如 409 业务冲突同时返回 HTTP 409），
 * 便于网关、监控与客户端按状态码识别失败；响应体仍保留 {@code code/message}，
 * 兼容既有前端对 body.code 的判断。</p>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @Autowired(required = false)
    private BusinessMetrics businessMetrics;

    /**
     * 统一失败响应：HTTP 状态码取业务码（400-599 之间），非法码退回 400。
     * 响应体保持 Result.fail(code, message)。
     */
    private ResponseEntity<Result<Void>> fail(int code, String message) {
        HttpStatus status = HttpStatus.resolve(code);
        if (status == null || !status.isError()) {
            status = HttpStatus.BAD_REQUEST;
        }
        return ResponseEntity.status(status).body(Result.fail(code, message));
    }

    // ==================== 业务异常 ====================

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException e) {
        if (businessMetrics != null) {
            ServletRequestAttributes attributes =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            String requestPath = attributes == null ? null : attributes.getRequest().getRequestURI();
            businessMetrics.recordBusinessFailure(requestPath, e.getCode(), e.getMessage());
        }
        log.warn("业务异常: code={}, message={}", e.getCode(), e.getMessage());
        return fail(e.getCode(), e.getMessage());
    }

    // ==================== 参数校验异常 ====================

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleValidException(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError != null ? fieldError.getDefaultMessage() : "参数校验失败";
        return fail(400, message);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<Result<Void>> handleBindException(BindException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError != null ? fieldError.getDefaultMessage() : "参数校验失败";
        return fail(400, message);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraintViolationException(ConstraintViolationException e) {
        // 提取第一条用户可读的校验消息，避免暴露技术路径
        String message = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .filter(m -> m != null && !m.isBlank())
                .findFirst()
                .orElse("参数校验失败");
        return fail(400, message);
    }

    // Spring 6.1 起，@Validated 控制器方法参数（@RequestParam 上的约束）校验失败
    // 抛 HandlerMethodValidationException 而非 ConstraintViolationException，
    // 缺少此处理器时所有非法提交会落入通用兜底返回 500（如家长请假原因校验）
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Result<Void>> handleHandlerMethodValidation(HandlerMethodValidationException e) {
        String message = e.getAllValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream())
                .map(MessageSourceResolvable::getDefaultMessage)
                .filter(m -> m != null && !m.isBlank())
                .findFirst()
                .orElse("参数校验失败");
        return fail(400, message);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        return fail(400, "缺少必要参数：" + e.getParameterName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return fail(400, "参数类型错误，请检查参数格式");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        return fail(400, "请求体格式错误或为空，请检查数据格式");
    }

    // ==================== 请求方式异常 ====================

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return fail(405, "请求方式不正确，请使用：" + e.getSupportedHttpMethods());
    }

    // Content-Type 不受支持语义上是 415，缺少处理器会落入通用兜底返回 500
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return fail(415, "不支持的请求内容类型：" + e.getContentType());
    }

    // 上传文件超过大小限制应返回友好提示，而非通用 500
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleMaxUploadSize(MaxUploadSizeExceededException e) {
        return fail(400, "上传文件大小超过限制");
    }

    // 上传请求缺少 multipart file 字段：应返回 400 而非落入通用 500
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Result<Void>> handleMissingPart(MissingServletRequestPartException e) {
        return fail(400, "缺少上传文件：" + e.getRequestPartName());
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Result<Void>> handleMultipart(MultipartException e) {
        return fail(400, "上传请求格式错误，请重新选择文件");
    }

    /**
     * SSE 长连接满 30 分钟超时（AsyncRequestTimeoutException）：响应已按 text/event-stream 提交，
     * 此时尝试写 JSON 会二次抛异常并刷 ERROR 堆栈；直接结束且不写响应体。
     */
    @ExceptionHandler(AsyncRequestTimeoutException.class)
    public void handleAsyncRequestTimeout(AsyncRequestTimeoutException e) {
        log.debug("异步请求超时（如 SSE 长连接达到上限），正常关闭连接: {}", e.getMessage());
    }

    // ==================== 404 处理 ====================

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<Result<Void>> handleNoHandlerFound(NoHandlerFoundException e) {
        return fail(404, "请求的资源不存在");
    }

    // ==================== 数据库异常 ====================

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Result<Void>> handleDuplicateKey(DuplicateKeyException e) {
        log.warn("数据重复", e);
        return fail(409, "数据已存在，请勿重复提交");
    }

    /** 数据库字段 → 用户可读名称，用于超长/非法字符的字段级提示 */
    private static final java.util.Map<String, String> FIELD_LABELS = java.util.Map.ofEntries(
            java.util.Map.entry("name", "姓名"),
            java.util.Map.entry("real_name", "姓名"),
            java.util.Map.entry("student_name", "学员姓名"),
            java.util.Map.entry("teacher_name", "教师姓名"),
            java.util.Map.entry("username", "用户名"),
            java.util.Map.entry("remark", "备注"),
            java.util.Map.entry("reason", "原因"),
            java.util.Map.entry("title", "标题"),
            java.util.Map.entry("content", "内容"),
            java.util.Map.entry("phone", "手机号"),
            java.util.Map.entry("address", "地址"),
            java.util.Map.entry("class_name", "班级名称"),
            java.util.Map.entry("course_name", "课程名称"),
            java.util.Map.entry("description", "描述"),
            java.util.Map.entry("certificate_no", "证书编号"),
            java.util.Map.entry("suggestion", "建议"),
            java.util.Map.entry("feedback", "反馈"));

    private static final java.util.regex.Pattern DB_COLUMN_PATTERN =
            java.util.regex.Pattern.compile("column '([^']+)'", java.util.regex.Pattern.CASE_INSENSITIVE);

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Result<Void>> handleDataIntegrity(DataIntegrityViolationException e) {
        log.warn("数据完整性冲突", e);
        // 提取最有用的信息
        String msg = e.getMostSpecificCause().getMessage();
        String lower = msg != null ? msg.toLowerCase(java.util.Locale.ROOT) : "";
        // 字段超长（严格模式 Data too long / 非严格模式 Data truncated）应返回 400 字段级提示，
        // 而不是笼统的 409「数据操作冲突」，否则用户不知道是姓名、备注还是哪个字段过长。
        if (lower.contains("data too long") || lower.contains("data truncated")) {
            java.util.regex.Matcher matcher = DB_COLUMN_PATTERN.matcher(msg);
            String column = matcher.find() ? matcher.group(1) : "";
            String label = FIELD_LABELS.getOrDefault(column, column.isBlank() ? "内容" : column);
            return fail(400, "字段「" + label + "」内容过长，请精简后重试");
        }
        if (lower.contains("incorrect string value")) {
            return fail(400, "字段包含数据库不支持的字符（如 emoji），请调整后重试");
        }
        if (msg != null && msg.contains("Duplicate entry")) {
            return fail(409, "数据重复，该记录已存在");
        }
        if (msg != null && msg.contains("foreign key")) {
            return fail(409, "该数据被其他记录引用，无法删除");
        }
        return fail(409, "数据操作冲突，请检查数据是否合法");
    }

    // ==================== 通用兜底 ====================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleException(Exception e) {
        log.error("系统异常", e);
        return fail(500, "服务器内部错误，请稍后再试");
    }
}
