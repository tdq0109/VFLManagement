package vn.vfl.crm.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import java.time.ZoneId;
import java.util.TimeZone;

/**
 * Đặt múi giờ mặc định của JVM trước khi bất cứ kết nối database nào được mở.
 *
 * <h2>Vì sao cần tồn tại</h2>
 *
 * Máy Windows đặt vùng "SE Asia Standard Time"; JRE ánh xạ nó thành
 * <strong>{@code Asia/Saigon}</strong>. Driver PostgreSQL gửi tên múi giờ mặc định của JVM
 * trong gói startup, và PostgreSQL từ 16 trở đi <strong>không nhận</strong> tên đó nữa —
 * {@code Asia/Saigon} chỉ còn là liên kết tương thích ngược, không phải giá trị đặt được:
 *
 * <pre>FATAL: invalid value for parameter "TimeZone": "Asia/Saigon"</pre>
 *
 * Ứng dụng chết ngay lúc dựng {@code EntityManagerFactory}, trước cả khi có gì để gỡ lỗi.
 *
 * <p>Trước đây việc này được né bằng cờ dòng lệnh {@code -Duser.timezone=Asia/Ho_Chi_Minh}.
 * Cờ đó chỉ có tác dụng ở nơi ai đó nhớ gõ nó: chạy từ IntelliJ là hỏng, và lỗi hiện ra dưới
 * dạng một stack trace Hibernate dài không nhắc gì tới múi giờ ở ba dòng đầu. Một điều kiện
 * bắt buộc để ứng dụng chạy được thì phải nằm TRONG ứng dụng.
 *
 * <h2>Vì sao là {@code EnvironmentPostProcessor}, không phải {@code main()}</h2>
 *
 * {@code main()} không chạy trong test: {@code @SpringBootTest} dựng context thẳng. Đặt ở đó
 * thì môi trường test vẫn phải mang cờ, tức vẫn là cùng một cái bẫy ở chỗ khác.
 * {@code EnvironmentPostProcessor} chạy rất sớm và chạy cho MỌI đường khởi động — IntelliJ,
 * {@code mvn spring-boot:run}, {@code java -jar}, và test.
 *
 * <h2>Vì sao Asia/Ho_Chi_Minh chứ không phải UTC</h2>
 *
 * Cùng một mốc thời gian với {@code Asia/Saigon}, chỉ khác cái tên mà PostgreSQL chịu nhận.
 * Không chọn UTC vì nghiệp vụ tính ngày theo giờ Việt Nam: một hợp đồng lập lúc 01:00 giờ địa
 * phương sẽ mang ngày của HÔM TRƯỚC nếu JVM chạy theo UTC, và các truy vấn báo cáo đã viết
 * {@code at time zone 'Asia/Ho_Chi_Minh'} sẽ lệch với những chỗ dùng ngày của JVM.
 *
 * <p>Lưu trữ vẫn là UTC — {@code spring.jpa.properties.hibernate.jdbc.time_zone: UTC} không
 * đổi. Đây chỉ là múi giờ mà JVM và phiên database nói chuyện với nhau.
 *
 * <p>Đổi được bằng {@code CRM_TIMEZONE} (biến môi trường) hoặc {@code -Dcrm.timezone=...},
 * cho trường hợp triển khai ở vùng khác.
 */
public class MuiGioMacDinh implements EnvironmentPostProcessor, Ordered {

    static final String MAC_DINH = "Asia/Ho_Chi_Minh";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication app) {
        String mong = env.getProperty("crm.timezone",
                System.getenv().getOrDefault("CRM_TIMEZONE", MAC_DINH));

        ZoneId vung;
        try {
            vung = ZoneId.of(mong);
        } catch (RuntimeException e) {
            /* Tên vùng sai thì lùi về mặc định thay vì để ứng dụng chết vì một biến cấu hình:
               thà chạy đúng múi giờ nghiệp vụ còn hơn không chạy. */
            vung = ZoneId.of(MAC_DINH);
        }

        if (!vung.getId().equals(TimeZone.getDefault().getID())) {
            TimeZone.setDefault(TimeZone.getTimeZone(vung));
            /* Driver PostgreSQL đọc user.timezone ở một số đường, nên đặt cả hai cho khớp. */
            System.setProperty("user.timezone", vung.getId());
        }
    }

    @Override
    public int getOrder() {
        // Trước mọi thứ khác: phải xong trước khi DataSource được dựng.
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
