package vn.vfl.crm.service.khuonmat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.vfl.crm.exception.ProblemException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1:1 face check against the webcam face service ({@code poc/face-checkin}, POST /api/so-sanh): are the frames just
 * taken the same person as the registered profile photos? The service is stateless for this call (nothing is
 * stored) and runs inside the private network only; {@code FACE_URL} empty = face check is off.
 */
@Component
public class FaceMatchClient {

    /** @param reason when not matched: khong-thay-mat | nhieu-nguoi | mat-qua-nho | nghi-gia | khong-khop */
    public record Result(boolean match, Double score, String reason) {}

    private final String baseUrl;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public FaceMatchClient(@Value("${app.face-match.url:}") String baseUrl, ObjectMapper json) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.json = json;
    }

    public boolean enabled() {
        return !baseUrl.isEmpty();
    }

    public Result compare(List<byte[]> samples, List<byte[]> frames) {
        if (!enabled()) {
            throw new ProblemException(503, "Chưa bật nhận diện khuôn mặt — liên hệ quản trị hệ thống.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mau", samples.stream().map(FaceMatchClient::dataUrl).toList());
        body.put("anh", frames.stream().map(FaceMatchClient::dataUrl).toList());
        HttpResponse<String> res;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/so-sanh"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                    .build();
            res = http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new ProblemException(503, "Không gọi được dịch vụ nhận diện khuôn mặt — thử lại sau.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProblemException(503, "Không gọi được dịch vụ nhận diện khuôn mặt — thử lại sau.");
        }
        try {
            JsonNode n = json.readTree(res.body());
            if (res.statusCode() == 422) {
                throw new ProblemException(409, n.path("detail").asText(
                        "Ảnh hồ sơ không thấy khuôn mặt — đăng ký lại khuôn mặt."));
            }
            if (res.statusCode() != 200) {
                throw new ProblemException(502, "Dịch vụ nhận diện khuôn mặt trả lỗi " + res.statusCode() + ".");
            }
            return new Result(n.path("khop").asBoolean(false),
                    n.path("diem").isNumber() ? n.path("diem").asDouble() : null,
                    n.path("lyDo").isTextual() ? n.path("lyDo").asText() : null);
        } catch (IOException e) {
            throw new ProblemException(502, "Dịch vụ nhận diện khuôn mặt trả dữ liệu không đọc được.");
        }
    }

    /**
     * Decodes webcam frames sent as base64 / data URLs (field {@code photos}): JPEG only, at most {@code maxFrames}
     * frames of {@code maxBytes} each.
     */
    public static List<byte[]> decodeFrames(List<String> texts, int maxFrames, int maxBytes) {
        if (texts == null || texts.isEmpty()) {
            throw ProblemException.field(400, "Chưa có ảnh chụp.", "photos", "Quét khuôn mặt bằng camera rồi thử lại.");
        }
        if (texts.size() > maxFrames) {
            throw ProblemException.field(400, "Quá nhiều ảnh.", "photos", "Tối đa " + maxFrames + " ảnh.");
        }
        List<byte[]> out = new java.util.ArrayList<>();
        for (String text : texts) {
            String b64 = text == null ? "" : text.trim();
            int comma = b64.startsWith("data:") ? b64.indexOf(',') : -1;
            if (comma >= 0) b64 = b64.substring(comma + 1);
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(b64);
            } catch (IllegalArgumentException e) {
                throw ProblemException.field(400, "Ảnh không hợp lệ.", "photos", "Chụp lại ảnh.");
            }
            if (bytes.length < 3 || (bytes[0] & 0xFF) != 0xFF || (bytes[1] & 0xFF) != 0xD8
                    || (bytes[2] & 0xFF) != 0xFF) {
                throw ProblemException.field(400, "Ảnh không hợp lệ.", "photos", "Ảnh phải là JPEG — chụp lại ảnh.");
            }
            if (bytes.length > maxBytes) {
                throw ProblemException.field(400, "Ảnh quá lớn.", "photos",
                        "Mỗi ảnh tối đa " + maxBytes / 1024 + " KB.");
            }
            out.add(bytes);
        }
        return out;
    }

    /** User-facing sentence for a face service refusal reason. */
    public static String message(String reason) {
        return switch (reason == null ? "" : reason) {
            case "khong-thay-mat" -> "Không thấy khuôn mặt — nhìn thẳng vào camera, đủ sáng rồi thử lại.";
            case "nhieu-nguoi" -> "Có nhiều người trong khung hình — chỉ để một người trong khung hình.";
            case "mat-qua-nho" -> "Mặt quá nhỏ — đưa camera lại gần hơn.";
            case "nghi-gia" -> "Nghi dùng ảnh thay mặt thật — quét bằng khuôn mặt thật.";
            default -> "Khuôn mặt không khớp với hồ sơ đã đăng ký — nhìn thẳng vào camera rồi thử lại.";
        };
    }

    private static String dataUrl(byte[] jpeg) {
        return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg);
    }
}
