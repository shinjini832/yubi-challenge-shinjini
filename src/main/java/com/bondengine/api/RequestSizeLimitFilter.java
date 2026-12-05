package com.bondengine.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rejects HTTP requests exceeding {@link ApiProperties#getMaxRequestBytes()} with an RFC 7807
 * {@code 413 Payload Too Large} problem response.
 */
@Component
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    private final ApiProperties apiProperties;
    private final ObjectMapper objectMapper;

    public RequestSizeLimitFilter(ApiProperties apiProperties, ObjectMapper objectMapper) {
        this.apiProperties = apiProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        long maxBytes = apiProperties.getMaxRequestBytes();
        long contentLength = request.getContentLengthLong();
        if (contentLength > maxBytes) {
            writePayloadTooLarge(response, contentLength, maxBytes, request.getRequestURI());
            return;
        }

        // For chunked requests without Content-Length, enforce byte cap while reading the stream
        if (contentLength < 0 && hasBodyMethod(request.getMethod())) {
            byte[] buffer = new byte[8192];
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            try (InputStream in = request.getInputStream()) {
                int read;
                long total = 0;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) {
                        writePayloadTooLarge(response, total, maxBytes, request.getRequestURI());
                        return;
                    }
                    captured.write(buffer, 0, read);
                }
            }
            byte[] bodyBytes = captured.toByteArray();
            HttpServletRequest wrapped = new BufferedBodyRequestWrapper(request, bodyBytes);
            filterChain.doFilter(wrapped, response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static boolean hasBodyMethod(String method) {
        return "POST".equalsIgnoreCase(method)
                || "PUT".equalsIgnoreCase(method)
                || "PATCH".equalsIgnoreCase(method);
    }

    private void writePayloadTooLarge(
            HttpServletResponse response, long actualBytes, long maxBytes, String uri)
            throws IOException {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "Request body size (" + actualBytes + " bytes) exceeds limit of " + maxBytes + " bytes");
        detail.setTitle("Request Payload Too Large");
        detail.setType(URI.create("urn:bondengine:error:REQUEST_TOO_LARGE"));
        detail.setInstance(URI.create(uri));
        detail.setProperty("errorCode", "REQUEST_TOO_LARGE");

        response.setStatus(HttpStatus.PAYLOAD_TOO_LARGE.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), detail);
    }

    private static final class BufferedBodyRequestWrapper extends HttpServletRequestWrapper {
        private final byte[] body;

        BufferedBodyRequestWrapper(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream bais = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return bais.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                }

                @Override
                public int read() {
                    return bais.read();
                }
            };
        }
    }
}
