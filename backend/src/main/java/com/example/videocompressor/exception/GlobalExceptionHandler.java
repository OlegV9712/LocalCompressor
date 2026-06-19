package com.example.videocompressor.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import com.example.videocompressor.config.VideoCompressorProperties;

import java.util.HashMap;
import java.util.Map;

@ControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final VideoCompressorProperties properties;

    public GlobalExceptionHandler(VideoCompressorProperties properties) {
        this.properties = properties;
    }

    @ExceptionHandler(FileValidationException.class)
    public ResponseEntity<Object> handleValidation(FileValidationException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("error", "validation_error");
        body.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(CompressionException.class)
    public ResponseEntity<Object> handleCompression(CompressionException ex) {
        log.error("Compression error", ex);
        Map<String, Object> body = new HashMap<>();
        body.put("error", "compression_error");
        body.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Object> handleMaxSize(MaxUploadSizeExceededException ex) {
        log.warn("Upload too large", ex);
        Map<String, Object> body = new HashMap<>();
        body.put("error", "max_upload_size_exceeded");
        int maxMb = properties != null ? properties.getMaxFileSizeMb() : 0;
        body.put("message", "File exceeds maximum allowed size of " + maxMb + " MB");
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleAll(Exception ex) {
        log.error("Unhandled error", ex);
        Map<String, Object> body = new HashMap<>();
        body.put("error", "internal_error");
        body.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
