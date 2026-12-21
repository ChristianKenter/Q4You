package app.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class VideoDTO {
    private int videoId;
    private String topic;
    private String title;
    private String createdAt;
    public VideoDTO(int videoId, String topic, String title, LocalDateTime createdAt) {
        this.videoId = videoId;
        this.topic = topic;
        this.title = title == null ? topic : title;
        this.createdAt = createdAt.toString();
    }
}
