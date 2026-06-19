package com.example.videocompressor.service;

import com.example.videocompressor.dto.CompressResponse;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;

public interface VideoCompressionService {
    CompressResponse compress(MultipartFile file, HttpServletRequest request) throws Exception;

    Resource loadAsResource(String id) throws Exception;

    // Return processing status (processing/done/error) and logs/progress if available
    com.example.videocompressor.dto.CompressionStatus getStatus(String id) throws Exception;

    // Start compression asynchronously: returns a CompressResponse with id; compression happens in background
    CompressResponse startCompression(MultipartFile file, HttpServletRequest request) throws Exception;
}
