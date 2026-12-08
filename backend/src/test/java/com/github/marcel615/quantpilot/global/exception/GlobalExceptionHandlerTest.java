package com.github.marcel615.quantpilot.global.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@WebMvcTest(GlobalExceptionHandlerTest.ProbeController.class)
// The probe routes test the MVC error handling, not the access rules of the security filters.
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
@DisplayName("GlobalExceptionHandler")
class GlobalExceptionHandlerTest {
    @Autowired
    private MockMvc mvc;

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private Logger handlerLogger;

    @BeforeEach
    void captureHandlerLogs() {
        handlerLogger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        logs.start();
        handlerLogger.addAppender(logs);
    }

    @AfterEach
    void releaseHandlerLogs() {
        handlerLogger.detachAppender(logs);
        logs.stop();
    }

    @Nested
    @DisplayName("비즈니스 예외")
    class BusinessFailures {
        @Test
        @DisplayName("ErrorCode의 상태와 서비스 코드, 빈 errors 배열을 JSON으로 반환한다")
        void returnsTheCodeStatusAndAnEmptyErrorList() throws Exception {
            mvc.perform(get("/probe/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                    {"code":"MARKET_INSTRUMENT_NOT_FOUND","message":"지원하지 않는 종목입니다.","errors":[]}
                    """, JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("필드별 오류가 있으면 필드 경로와 메시지를 같은 구조에 담는다")
        void carriesFieldErrorsInTheSameStructure() throws Exception {
            mvc.perform(get("/probe/fields"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ANALYSIS_INVALID_CONDITIONS"))
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[1].field").value("period.endDate"))
                .andExpect(jsonPath("$.errors[1].message").value("종료일을 확인하세요."));
        }

        @Test
        @DisplayName("브라우저가 text/html을 요청해도 JSON 오류 계약을 반환한다")
        void keepsTheJsonContentTypeForABrowserNavigation() throws Exception {
            mvc.perform(get("/probe/not-found").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("MARKET_INSTRUMENT_NOT_FOUND"));
        }

        @Test
        @DisplayName("원인 예외의 메시지는 외부 응답에 노출하지 않는다")
        void hidesTheCauseOfAnUpstreamFailure() throws Exception {
            MvcResult result = mvc.perform(get("/probe/upstream"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("ANALYSIS_UNAVAILABLE"))
                .andReturn();

            assertThat(result.getResponse().getContentAsString()).doesNotContain("10.0.0.7", "connection refused");
        }

        @Test
        @DisplayName("원인 예외가 있는 5xx는 오류 코드와 함께 스택 트레이스를 기록한다")
        void logsAServerFailureWithItsCause() throws Exception {
            mvc.perform(get("/probe/upstream")).andExpect(status().isBadGateway());

            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.ERROR);
                assertThat(event.getFormattedMessage())
                    .isEqualTo("Request GET /probe/upstream failed with ANALYSIS_UNAVAILABLE");
                assertThat(event.getThrowableProxy().getCause().getMessage()).contains("connection refused");
            });
        }

        @Test
        @DisplayName("원인 예외가 없는 5xx는 스택 트레이스 없이 경고로 기록한다")
        void logsAnExpectedOutageWithoutATrace() throws Exception {
            mvc.perform(get("/probe/outage")).andExpect(status().isServiceUnavailable());

            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage())
                    .isEqualTo("Request GET /probe/outage failed with MARKET_CATALOG_UNAVAILABLE");
                assertThat(event.getThrowableProxy()).isNull();
            });
        }
    }

    @Nested
    @DisplayName("프레임워크 입력 오류")
    class FrameworkFailures {
        @Test
        @DisplayName("필수 파라미터가 없으면 파라미터 이름을 필드로 알려준다")
        void namesTheMissingParameter() throws Exception {
            mvc.perform(get("/probe/count"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("count"))
                .andExpect(jsonPath("$.errors[0].message").value("필수 값이 없습니다."));
        }

        @Test
        @DisplayName("파라미터 타입이 맞지 않으면 파라미터 이름을 필드로 알려준다")
        void namesTheParameterWithAWrongType() throws Exception {
            mvc.perform(get("/probe/count").param("count", "many"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("count"))
                .andExpect(jsonPath("$.errors[0].message").value("값의 형식이 올바르지 않습니다."));
        }

        @Test
        @DisplayName("읽을 수 없는 본문은 body 필드 오류로 알려준다")
        void reportsAnUnreadableBodyAsABodyError() throws Exception {
            mvc.perform(post("/probe/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("""
                    {"code":"REQUEST_BODY_UNREADABLE","message":"요청 본문의 형식이 올바르지 않습니다.",
                     "errors":[{"field":"body","message":"요청 본문의 형식이 올바르지 않습니다."}]}
                    """, JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("없는 경로·지원하지 않는 메서드·미디어 타입을 같은 구조로 알려준다")
        void mapsRoutingAndMediaTypeFailures() throws Exception {
            mvc.perform(get("/probe/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REQUEST_NOT_FOUND"))
                .andExpect(jsonPath("$.errors").isEmpty());
            mvc.perform(post("/probe/count"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "GET"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("REQUEST_METHOD_NOT_ALLOWED"));
            mvc.perform(post("/probe/body").contentType(MediaType.TEXT_PLAIN).content("text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("REQUEST_UNSUPPORTED_MEDIA_TYPE"));
        }

        @Test
        @DisplayName("지원하지 않는 메서드의 405는 Allow 헤더를 유지하고 text/html 요청에도 JSON으로 응답한다")
        void keepsTheAllowHeaderForABrowserNavigation() throws Exception {
            mvc.perform(post("/probe/count").accept(MediaType.TEXT_HTML))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "GET"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                    {"code":"REQUEST_METHOD_NOT_ALLOWED","message":"지원하지 않는 요청 방식입니다.","errors":[]}
                    """, JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("지원하지 않는 미디어 타입의 415는 Accept 헤더를 유지한다")
        void keepsTheAcceptHeaderOfAnUnsupportedMediaType() throws Exception {
            mvc.perform(post("/probe/body").contentType(MediaType.TEXT_PLAIN).content("text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(header().string("Accept", MediaType.APPLICATION_JSON_VALUE))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                    {"code":"REQUEST_UNSUPPORTED_MEDIA_TYPE","message":"지원하지 않는 요청 본문 형식입니다.","errors":[]}
                    """, JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("제공할 수 없는 응답 형식의 406도 같은 구조의 JSON으로 응답한다")
        void answersANotAcceptableRequestWithJson() throws Exception {
            mvc.perform(get("/probe/json").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                    {"code":"REQUEST_NOT_ACCEPTABLE","message":"요청한 응답 형식을 제공할 수 없습니다.","errors":[]}
                    """, JsonCompareMode.STRICT));
        }

        @Test
        @DisplayName("없는 경로의 404는 text/html 요청에도 JSON으로 응답한다")
        void answersAMissingPathWithJsonForABrowserNavigation() throws Exception {
            mvc.perform(get("/probe/missing").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("REQUEST_NOT_FOUND"));
        }
    }

    @Nested
    @DisplayName("프레임워크 상태 예외")
    class ResponseStatusFailures {
        @Test
        @DisplayName("ResponseStatusException은 폴백에 가로채이지 않고 원래 상태의 공통 오류로 응답한다")
        void keepsTheStatusOfAResponseStatusException() throws Exception {
            mvc.perform(get("/probe/conflict"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.errors").isEmpty());
        }

        @Test
        @DisplayName("ResponseStatusException의 5xx 상태도 폴백의 500으로 바꾸지 않고 요청 정보와 함께 기록한다")
        void keepsAndLogsTheServerStatusOfAResponseStatusException() throws Exception {
            mvc.perform(get("/probe/unavailable"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("SERVER_INTERNAL_ERROR"))
                .andExpect(jsonPath("$.errors").isEmpty());

            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.ERROR);
                assertThat(event.getFormattedMessage()).isEqualTo("Framework failure on GET /probe/unavailable");
                assertThat(event.getThrowableProxy()).isNotNull();
            });
        }

        @Test
        @DisplayName("4xx 프레임워크 오류는 장애 로그를 남기지 않는다")
        void doesNotLogAClientFailure() throws Exception {
            mvc.perform(get("/probe/conflict")).andExpect(status().isConflict());

            assertThat(logs.list).isEmpty();
        }
    }

    @Nested
    @DisplayName("예상하지 못한 시스템 장애")
    class UnexpectedFailures {
        @Test
        @DisplayName("내부 예외 메시지 없이 500 공통 오류만 반환한다")
        void hidesTheInternalDetails() throws Exception {
            MvcResult result = mvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                    {"code":"SERVER_INTERNAL_ERROR","message":"서버에서 요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.","errors":[]}
                    """, JsonCompareMode.STRICT))
                .andReturn();

            assertThat(result.getResponse().getContentAsString()).doesNotContain("jdbc:", "IllegalStateException");
        }

        @Test
        @DisplayName("요청 메서드·URI와 원인 예외의 스택 트레이스를 오류로 기록한다")
        void logsTheRequestAndTheStackTrace() throws Exception {
            mvc.perform(get("/probe/boom")).andExpect(status().isInternalServerError());

            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.ERROR);
                assertThat(event.getFormattedMessage()).isEqualTo("Unexpected failure on GET /probe/boom");
                assertThat(event.getThrowableProxy().getClassName()).isEqualTo("java.lang.IllegalStateException");
            });
        }
    }

    @RestController
    static class ProbeController {
        @GetMapping("/probe/not-found")
        String notFound() {
            throw new BusinessException(ErrorCode.INSTRUMENT_NOT_FOUND);
        }

        @GetMapping("/probe/fields")
        String fields() {
            throw new BusinessException(ErrorCode.INVALID_CONDITIONS, List.of(
                new FieldError("symbols", "종목을 확인하세요."),
                new FieldError("period.endDate", "종료일을 확인하세요.")));
        }

        @GetMapping("/probe/upstream")
        String upstream() {
            throw new BusinessException(ErrorCode.ANALYTICS_UNAVAILABLE,
                new IllegalStateException("connection refused by 10.0.0.7"));
        }

        @GetMapping("/probe/count")
        String count(@RequestParam int count) {
            return "ok";
        }

        @PostMapping(value = "/probe/body", consumes = MediaType.APPLICATION_JSON_VALUE)
        String body(@RequestBody List<String> body) {
            return "ok";
        }

        @GetMapping("/probe/conflict")
        String conflict() {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "already running");
        }

        @GetMapping("/probe/outage")
        String outage() {
            throw new BusinessException(ErrorCode.MARKET_CATALOG_UNAVAILABLE);
        }

        @GetMapping("/probe/unavailable")
        String unavailable() {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "maintenance window");
        }

        @GetMapping(value = "/probe/json", produces = MediaType.APPLICATION_JSON_VALUE)
        String json() {
            return "{}";
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("jdbc:postgresql://db/quantpilot failed");
        }
    }
}
