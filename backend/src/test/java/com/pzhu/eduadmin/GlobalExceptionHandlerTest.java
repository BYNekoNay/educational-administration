package com.pzhu.eduadmin;

import com.pzhu.eduadmin.common.GlobalExceptionHandler;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("全局异常处理单元测试")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    /** 提取响应体，便于断言 body 中的 code/message */
    private Result<Void> body(ResponseEntity<Result<Void>> response) {
        return response.getBody();
    }

    @Test
    @DisplayName("BusinessException — 返回对应 code 和 message，HTTP 状态码同步")
    void handleBusinessException() {
        ResponseEntity<Result<Void>> response =
                handler.handleBusinessException(new BusinessException(404, "资源不存在"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(body(response).getCode()).isEqualTo(404);
        assertThat(body(response).getMessage()).isEqualTo("资源不存在");
    }

    @Test
    @DisplayName("BusinessException 默认 code")
    void handleBusinessException_DefaultCode() {
        ResponseEntity<Result<Void>> response =
                handler.handleBusinessException(new BusinessException("操作失败"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(body(response).getCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("BusinessException 409 — HTTP 409 且保留 body code")
    void handleBusinessException_Conflict() {
        ResponseEntity<Result<Void>> response =
                handler.handleBusinessException(new BusinessException(409, "薪资存在未考勤课次"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(body(response).getCode()).isEqualTo(409);
        assertThat(body(response).getMessage()).contains("未考勤");
    }

    @Test
    @DisplayName("MethodArgumentNotValidException — 提取 fieldError 消息")
    void handleValidException() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "obj");
        bindingResult.addError(new FieldError("obj", "name", "姓名不能为空"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, bindingResult);

        ResponseEntity<Result<Void>> response = handler.handleValidException(ex);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(body(response).getCode()).isEqualTo(400);
        assertThat(body(response).getMessage()).isEqualTo("姓名不能为空");
    }

    @Test
    @DisplayName("BindException — 提取 fieldError 消息")
    void handleBindException() {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "obj");
        bindingResult.addError(new FieldError("obj", "age", "年龄不能为空"));
        BindException ex = new BindException(bindingResult);

        ResponseEntity<Result<Void>> response = handler.handleBindException(ex);
        assertThat(body(response).getCode()).isEqualTo(400);
        assertThat(body(response).getMessage()).isEqualTo("年龄不能为空");
    }

    @Test
    @DisplayName("ConstraintViolationException — 提取第一条违规消息")
    @SuppressWarnings("unchecked")
    void handleConstraintViolationException() {
        ConstraintViolation<Object> cv = (ConstraintViolation<Object>)
                org.mockito.Mockito.mock(ConstraintViolation.class);
        org.mockito.Mockito.when(cv.getMessage()).thenReturn("手机号不能为空");
        ConstraintViolationException ex = new ConstraintViolationException("msg", Set.of(cv));

        ResponseEntity<Result<Void>> response = handler.handleConstraintViolationException(ex);
        assertThat(body(response).getMessage()).isEqualTo("手机号不能为空");
    }

    @Test
    @DisplayName("MissingServletRequestParameterException — 参数缺失提示")
    void handleMissingParam() {
        MissingServletRequestParameterException ex =
                new MissingServletRequestParameterException("userId", "Long");

        ResponseEntity<Result<Void>> response = handler.handleMissingParam(ex);
        assertThat(body(response).getMessage()).contains("userId");
    }

    @Test
    @DisplayName("MethodArgumentTypeMismatchException — 类型错误")
    void handleTypeMismatch() {
        MethodArgumentTypeMismatchException ex =
                new MethodArgumentTypeMismatchException("123abc", Long.class, "id", null, null);

        ResponseEntity<Result<Void>> response = handler.handleTypeMismatch(ex);
        assertThat(body(response).getCode()).isEqualTo(400);
        assertThat(body(response).getMessage()).contains("参数类型错误");
    }

    @Test
    @DisplayName("HttpMessageNotReadableException — 格式错误")
    void handleNotReadable() {
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("bad json");

        ResponseEntity<Result<Void>> response = handler.handleNotReadable(ex);
        assertThat(body(response).getMessage()).contains("格式错误");
    }

    @Test
    @DisplayName("HttpRequestMethodNotSupportedException — 405")
    void handleMethodNotSupported() {
        HttpRequestMethodNotSupportedException ex =
                new HttpRequestMethodNotSupportedException("GET", List.of());

        ResponseEntity<Result<Void>> response = handler.handleMethodNotSupported(ex);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(body(response).getCode()).isEqualTo(405);
    }

    @Test
    @DisplayName("NoHandlerFoundException — 404")
    void handleNoHandlerFound() {
        org.springframework.web.servlet.NoHandlerFoundException ex =
                new org.springframework.web.servlet.NoHandlerFoundException("GET", "/api/nonexistent", null);

        ResponseEntity<Result<Void>> response = handler.handleNoHandlerFound(ex);
        assertThat(body(response).getCode()).isEqualTo(404);
        assertThat(body(response).getMessage()).contains("不存在");
    }

    // ==================== 数据库异常 ====================

    @Test
    @DisplayName("DuplicateKeyException — 409")
    void handleDuplicateKey() {
        DuplicateKeyException ex = new DuplicateKeyException("Duplicate entry 'admin'");

        ResponseEntity<Result<Void>> response = handler.handleDuplicateKey(ex);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(body(response).getCode()).isEqualTo(409);
    }

    @Test
    @DisplayName("DataIntegrityViolationException Duplicate entry — 409")
    void handleDataIntegrity_Duplicate() {
        SQLIntegrityConstraintViolationException cause =
                new SQLIntegrityConstraintViolationException("Duplicate entry 'x' for key 'uk_username'");
        DataIntegrityViolationException ex = new DataIntegrityViolationException("msg", cause);

        ResponseEntity<Result<Void>> response = handler.handleDataIntegrity(ex);
        assertThat(body(response).getMessage()).contains("重复");
    }

    @Test
    @DisplayName("DataIntegrityViolationException Data too long — 400 字段级提示")
    void handleDataIntegrity_DataTooLong() {
        java.sql.SQLException cause = new java.sql.SQLException(
                "Data too long for column 'remark' at row 1");
        DataIntegrityViolationException ex = new DataIntegrityViolationException("msg", cause);

        ResponseEntity<Result<Void>> response = handler.handleDataIntegrity(ex);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(body(response).getCode()).isEqualTo(400);
        assertThat(body(response).getMessage()).contains("备注").contains("过长");
    }

    @Test
    @DisplayName("DataIntegrityViolationException foreign key — 409")
    void handleDataIntegrity_ForeignKey() {
        SQLIntegrityConstraintViolationException cause =
                new SQLIntegrityConstraintViolationException("a foreign key constraint fails");
        DataIntegrityViolationException ex = new DataIntegrityViolationException("msg", cause);

        ResponseEntity<Result<Void>> response = handler.handleDataIntegrity(ex);
        assertThat(body(response).getMessage()).contains("被其他记录引用");
    }

    @Test
    @DisplayName("Exception 兜底 — 500")
    void handleException() {
        ResponseEntity<Result<Void>> response = handler.handleException(new RuntimeException("未知错误"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(body(response).getCode()).isEqualTo(500);
        assertThat(body(response).getMessage()).contains("服务器内部错误");
    }

    @Test
    @DisplayName("V53：上传缺少 file 字段返回 400 而非 500")
    void handleMissingPart() {
        ResponseEntity<Result<Void>> response =
                handler.handleMissingPart(new MissingServletRequestPartException("file"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(body(response).getCode()).isEqualTo(400);
        assertThat(body(response).getMessage()).contains("file");
    }

    @Test
    @DisplayName("V53：Multipart 请求格式错误返回 400")
    void handleMultipart() {
        ResponseEntity<Result<Void>> response = handler.handleMultipart(new MultipartException("bad multipart"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(body(response).getCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("V53：SSE 异步超时处理不向 event-stream 写 JSON（无异常）")
    void handleAsyncTimeout_noBody() {
        org.assertj.core.api.Assertions.assertThatCode(
                () -> handler.handleAsyncRequestTimeout(new AsyncRequestTimeoutException())).doesNotThrowAnyException();
    }
}
