package com.example.videocompressor.dto;

public class CompressionStatus {
    private String id;
    private String status; // processing, done, error
    private String logs;
    private Integer progress; // optional percent

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getLogs() { return logs; }
    public void setLogs(String logs) { this.logs = logs; }
    public Integer getProgress() { return progress; }
    public void setProgress(Integer progress) { this.progress = progress; }
}
