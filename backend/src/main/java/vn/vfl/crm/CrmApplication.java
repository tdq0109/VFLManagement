package vn.vfl.crm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code @EnableScheduling} bật đúng một job: {@code MembershipScheduleJob}, đưa gói đã hẹn
 * ngày sang {@code active}. Job ấy tự khoá bằng {@code pg_try_advisory_xact_lock} nên chạy
 * nhiều bản ứng dụng cũng chỉ một bản làm việc mỗi lượt, và tắt được bằng
 * {@code crm.jobs.kich-hoat-den-han.enabled=false}.
 */
@SpringBootApplication
@EnableScheduling
public class CrmApplication {

	public static void main(String[] args) {
		SpringApplication.run(CrmApplication.class, args);
	}

}
