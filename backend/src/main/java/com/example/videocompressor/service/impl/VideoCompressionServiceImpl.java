package com.example.videocompressor.service.impl;

import com.example.videocompressor.config.VideoCompressorProperties;
import com.example.videocompressor.dto.CompressResponse;
import com.example.videocompressor.dto.VideoMetadata;
import com.example.videocompressor.exception.CompressionException;
import com.example.videocompressor.exception.FileValidationException;
import com.example.videocompressor.service.VideoCompressionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class VideoCompressionServiceImpl implements VideoCompressionService {

    private static final Logger log = LoggerFactory.getLogger(VideoCompressionServiceImpl.class);

    private final VideoCompressorProperties properties;
    private final Path storageDir;
    private final Path compressedDir;
    private final Path metadataDir;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, VideoMetadata> metadataStore = new ConcurrentHashMap<>();
    private final Map<String, String> processStatus = new ConcurrentHashMap<>();
    private final Map<String, StringBuilder> processLogs = new ConcurrentHashMap<>();

    public VideoCompressionServiceImpl(VideoCompressorProperties properties) {
        this.properties = properties;
        this.storageDir = Paths.get(properties.getStorageLocation()).toAbsolutePath().normalize();
        this.compressedDir = storageDir.resolve("compressed");
        this.metadataDir = storageDir.resolve("metadata");
    }

    @PostConstruct
    public void init() throws IOException {
        Files.createDirectories(storageDir);
        Files.createDirectories(compressedDir);
        Files.createDirectories(metadataDir);
        // optionally load existing metadata on startup
        try {
            Files.list(metadataDir).filter(p -> p.toString().endsWith(".json")).forEach(p -> {
                try {
                    VideoMetadata md = mapper.readValue(p.toFile(), VideoMetadata.class);
                    metadataStore.put(md.getId(), md);
                } catch (IOException e) {
                    log.warn("Failed to read metadata file {}", p, e);
                }
            });
        } catch (IOException e) {
            log.warn("No metadata files loaded", e);
        }
    }

    @Override
    public CompressResponse compress(MultipartFile file, HttpServletRequest request) throws Exception {
        validateFile(file);

        String id = UUID.randomUUID().toString();
        Path inputFile = storageDir.resolve(id + "_input.mp4");
        Path outputFile = compressedDir.resolve(id + ".mp4");
        Path metaFile = metadataDir.resolve(id + ".json");

        // save input
        try (InputStream in = file.getInputStream(); OutputStream out = Files.newOutputStream(inputFile)) {
            in.transferTo(out);
        }

        long originalSize = Files.size(inputFile);

        Instant start = Instant.now();
        // build ffmpeg command
        ProcessBuilder pb = new ProcessBuilder();
        // basic command
        java.util.List<String> command = new java.util.ArrayList<>();
        command.add("ffmpeg");
        command.add("-y");
        command.add("-i");
        command.add(inputFile.toString());
        // video codec
        command.add("-vcodec");
        command.add("libx264");
        // crf
        command.add("-crf");
        command.add(String.valueOf(properties.getCrf()));
        // preset for reasonable speed/quality
        command.add("-preset");
        command.add("veryfast");
        // bitrate if set
        if (properties.getBitrate() != null && !properties.getBitrate().isBlank()) {
            command.add("-b:v");
            command.add(properties.getBitrate());
        }
        // resolution
        if (properties.getResolution() != null && !properties.getResolution().isBlank()) {
            command.add("-vf");
            command.add("scale=" + properties.getResolution());
        }
        // audio codec
        command.add("-acodec");
        command.add("aac");
        command.add("-b:a");
        command.add("128k");
        // output
        command.add(outputFile.toString());

        pb.command(command);
        pb.redirectErrorStream(true);

        log.info("Running ffmpeg command: {}", String.join(" ", command));

        Process process;
        StringBuilder logBuffer = new StringBuilder();

        try {
            process = pb.start();
        } catch (IOException e) {
            processStatus.put(id, "error");
            processLogs.put(id, new StringBuilder().append(e.getMessage()));
            throw new CompressionException("Failed to start ffmpeg process", e);
        }

        processStatus.put(id, "processing");
        processLogs.putIfAbsent(id, new StringBuilder());

        // capture output
        Thread loggerThread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    logBuffer.append(line).append(System.lineSeparator());
                    // also store into per-id logs for polling
                    processLogs.computeIfAbsent(id, k -> new StringBuilder()).append(line).append(System.lineSeparator());
                    log.debug(line);
                }
            } catch (IOException e) {
                log.warn("Error reading ffmpeg output", e);
            }
        }, "ffmpeg-output-reader");
        loggerThread.start();

        int exitCode = process.waitFor();
        loggerThread.join();

        Instant end = Instant.now();
        Duration duration = Duration.between(start, end);

        if (exitCode != 0) {
            log.error("ffmpeg failed with exit code {}. Output:\n{}", exitCode, logBuffer.toString());
            processStatus.put(id, "error");
            throw new CompressionException("ffmpeg failed to compress video. See logs for details.");
        }

        if (!Files.exists(outputFile)) {
            throw new CompressionException("ffmpeg did not produce an output file");
        }

        long compressedSize = Files.size(outputFile);

        VideoMetadata metadata = new VideoMetadata();
        metadata.setId(id);
        metadata.setOriginalFilename(file.getOriginalFilename());
        metadata.setOriginalSize(originalSize);
        metadata.setCompressedSize(compressedSize);
        metadata.setCrf(properties.getCrf());
        metadata.setBitrate(properties.getBitrate());
        metadata.setResolution(properties.getResolution());
        metadata.setProcessingTimeMillis(duration.toMillis());

        // persist metadata
        try (OutputStream os = Files.newOutputStream(metaFile)) {
            mapper.writeValue(os, metadata);
        }
        metadataStore.put(id, metadata);
        processStatus.put(id, "done");

        String downloadUrl = request.getScheme() + "://" + request.getServerName()
                + (request.getServerPort() == 80 || request.getServerPort() == 443 ? "" : ":" + request.getServerPort())
                + "/api/videos/" + id + "/download";

        CompressResponse response = new CompressResponse();
        response.setId(id);
        response.setOriginalSize(originalSize);
        response.setCompressedSize(compressedSize);
        response.setCompressionRatio(originalSize == 0 ? 0.0 : ((double) compressedSize / originalSize));
        response.setProcessingTimeMillis(duration.toMillis());
        response.setDownloadUrl(downloadUrl);
        response.setLogs(logBuffer.toString());

        return response;
    }

    @Override
    public Resource loadAsResource(String id) throws Exception {
        Path file = compressedDir.resolve(id + ".mp4");
        if (!Files.exists(file)) {
            throw new FileNotFoundException("Compressed file not found: " + id);
        }
        return new FileSystemResource(file.toFile());
    }

    @Override
    public CompressResponse startCompression(MultipartFile file, HttpServletRequest request) throws Exception {
        validateFile(file);
        String id = UUID.randomUUID().toString();
        Path inputFile = storageDir.resolve(id + "_input.mp4");
        Path outputFile = compressedDir.resolve(id + ".mp4");
        Path metaFile = metadataDir.resolve(id + ".json");

        // save input
        try (InputStream in = file.getInputStream(); OutputStream out = Files.newOutputStream(inputFile)) {
            in.transferTo(out);
        }

        // mark processing and start background thread
        processStatus.put(id, "processing");
        processLogs.putIfAbsent(id, new StringBuilder());

        Thread worker = new Thread(() -> {
            try {
                // reuse synchronous compress logic by calling private helper
                // build command
                ProcessBuilder pb = new ProcessBuilder();
                java.util.List<String> command = new java.util.ArrayList<>();
                command.add("ffmpeg");
                command.add("-y");
                command.add("-i");
                command.add(inputFile.toString());
                command.add("-vcodec");
                command.add("libx264");
                command.add("-crf");
                command.add(String.valueOf(properties.getCrf()));
                command.add("-preset");
                command.add("veryfast");
                if (properties.getBitrate() != null && !properties.getBitrate().isBlank()) {
                    command.add("-b:v");
                    command.add(properties.getBitrate());
                }
                if (properties.getResolution() != null && !properties.getResolution().isBlank()) {
                    command.add("-vf");
                    command.add("scale=" + properties.getResolution());
                }
                command.add("-acodec");
                command.add("aac");
                command.add("-b:a");
                command.add("128k");
                command.add(outputFile.toString());

                pb.command(command);
                pb.redirectErrorStream(true);
                processLogs.computeIfAbsent(id, k -> new StringBuilder()).append("Running: ").append(String.join(" ", command)).append("\n");

                Process p = pb.start();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        processLogs.computeIfAbsent(id, k -> new StringBuilder()).append(line).append(System.lineSeparator());
                        log.debug(line);
                    }
                }
                int exit = p.waitFor();
                if (exit != 0) {
                    processStatus.put(id, "error");
                    log.error("Background ffmpeg exit {} for id={}", exit, id);
                    return;
                }

                // write metadata
                long originalSize = Files.size(inputFile);
                long compressedSize = Files.size(outputFile);
                VideoMetadata metadata = new VideoMetadata();
                metadata.setId(id);
                metadata.setOriginalFilename(file.getOriginalFilename());
                metadata.setOriginalSize(originalSize);
                metadata.setCompressedSize(compressedSize);
                metadata.setCrf(properties.getCrf());
                metadata.setBitrate(properties.getBitrate());
                metadata.setResolution(properties.getResolution());
                metadata.setProcessingTimeMillis(0L);
                try (OutputStream os = Files.newOutputStream(metaFile)) {
                    mapper.writeValue(os, metadata);
                }
                metadataStore.put(id, metadata);
                processStatus.put(id, "done");
            } catch (Exception ex) {
                processStatus.put(id, "error");
                processLogs.computeIfAbsent(id, k -> new StringBuilder()).append("Exception: ").append(ex.getMessage());
                log.error("Async compression failed for id=" + id, ex);
            }
        }, "compress-worker-" + id);
        worker.start();

        CompressResponse resp = new CompressResponse();
        resp.setId(id);
        resp.setProcessingTimeMillis(0);
        resp.setOriginalSize(Files.size(inputFile));
        resp.setCompressedSize(0);
        resp.setCompressionRatio(0.0);
        resp.setLogs("started");
        return resp;
    }

    @Override
    public com.example.videocompressor.dto.CompressionStatus getStatus(String id) throws Exception {
        com.example.videocompressor.dto.CompressionStatus s = new com.example.videocompressor.dto.CompressionStatus();
        s.setId(id);
        String st = processStatus.get(id);
        if (st == null) {
            // if metadata exists, consider done
            if (metadataStore.containsKey(id)) {
                s.setStatus("done");
            } else {
                s.setStatus("unknown");
            }
        } else {
            s.setStatus(st);
        }
        StringBuilder logs = processLogs.get(id);
        s.setLogs(logs == null ? null : logs.toString());
        // no precise progress available yet
        s.setProgress(null);
        return s;
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new FileValidationException("File is empty");
        }
        if (!"video/mp4".equalsIgnoreCase(file.getContentType())) {
            // allow some clients to not set content-type correctly; also check extension
            String name = file.getOriginalFilename();
            if (name == null || !name.toLowerCase().endsWith(".mp4")) {
                throw new FileValidationException("Only MP4 files are accepted");
            }
        }
        long maxBytes = (long) properties.getMaxFileSizeMb() * 1024L * 1024L;
        if (file.getSize() > maxBytes) {
            throw new FileValidationException("File exceeds maximum allowed size of " + properties.getMaxFileSizeMb() + " MB");
        }
    }
}
