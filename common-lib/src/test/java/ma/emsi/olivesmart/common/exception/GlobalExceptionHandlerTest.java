package ma.emsi.olivesmart.common.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private HttpServletRequest mockRequest(String uri) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getRequestURI()).thenReturn(uri);
        return req;
    }

    @Test
    void mapsNotFoundTo404() {
        ResponseEntity<ApiErrorResponse> res = handler.handleNotFound(
                new ResourceNotFoundException("missing"), mockRequest("/api/parcels/1"));
        assertEquals(HttpStatus.NOT_FOUND, res.getStatusCode());
        assertEquals(404, res.getBody().status());
        assertEquals("/api/parcels/1", res.getBody().path());
    }

    @Test
    void mapsBusinessRuleToCustomOrDefaultStatus() {
        ResponseEntity<ApiErrorResponse> res409 = handler.handleBusinessRule(
                new BusinessRuleException("conflict", 409), mockRequest("/api/harvests/1"));
        assertEquals(HttpStatus.CONFLICT, res409.getStatusCode());

        ResponseEntity<ApiErrorResponse> resInvalid = handler.handleBusinessRule(
                new BusinessRuleException("bad", 999), mockRequest("/api/test"));
        assertEquals(HttpStatus.BAD_REQUEST, resInvalid.getStatusCode());
    }

    @Test
    void mapsForbiddenExceptionsTo403() {
        ResponseEntity<ApiErrorResponse> res1 = handler.handleForbidden(
                new AccessDeniedParcelException("denied"), mockRequest("/api/parcels/1"));
        ResponseEntity<ApiErrorResponse> res2 = handler.handleForbidden(
                new AccessDeniedException("denied"), mockRequest("/api/admin"));
        assertEquals(HttpStatus.FORBIDDEN, res1.getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, res2.getStatusCode());
    }

    @Test
    void mapsValidationAndIllegalArgAndGeneric() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "req");
        binding.addError(new FieldError("req", "areaHa", "must be positive"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, binding);

        ResponseEntity<ApiErrorResponse> valRes = handler.handleValidation(ex, mockRequest("/api/parcels"));
        assertEquals(HttpStatus.BAD_REQUEST, valRes.getStatusCode());
        assertEquals("must be positive", valRes.getBody().validationErrors().get("areaHa"));

        ResponseEntity<ApiErrorResponse> argRes = handler.handleIllegalArg(
                new IllegalArgumentException("bad arg"), null);
        assertEquals(HttpStatus.BAD_REQUEST, argRes.getStatusCode());
        assertEquals("", argRes.getBody().path());

        ResponseEntity<ApiErrorResponse> genRes = handler.handleGeneric(
                new RuntimeException("boom"), mockRequest("/api/err"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, genRes.getStatusCode());
    }
}
