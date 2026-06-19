package com.example.videocompressor.controller;

import com.example.videocompressor.dto.CompressResponse;
import com.example.videocompressor.service.VideoCompressionService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.Map;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private static final Logger log = LoggerFactory.getLogger(VideoController.class);

    private final VideoCompressionService compressionService;

    public VideoController(VideoCompressionService compressionService) {
        this.compressionService = compressionService;
    }

    @PostMapping(value = "/compress", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CompressResponse> compress(@RequestPart("file") MultipartFile file, HttpServletRequest request) throws Exception {
        log.info("Received compress request for file: {} (size={} bytes)", file.getOriginalFilename(), file.getSize());
        // start async compression and return id immediately
        CompressResponse response = compressionService.startCompression(file, request);
        log.info("Started async compression for id={}", response.getId());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable Map<String, String> pathVars) throws Exception {
        String id = pathVars.get("id");
        Resource resource = compressionService.loadAsResource(id);
        String filename = resource.getFilename();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }

    @GetMapping("/{id}/status")
    public ResponseEntity<com.example.videocompressor.dto.CompressionStatus> status(@PathVariable Map<String, String> pathVars) throws Exception {
        String id = pathVars.get("id");
        com.example.videocompressor.dto.CompressionStatus s = compressionService.getStatus(id);
        return ResponseEntity.ok(s);
    }
}
