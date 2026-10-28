package vn.vfl.crm.service.sales.contract.pdf;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Phông chữ nhúng vào PDF hợp đồng.
 *
 * <h2>Vì sao phải nhúng, và vì sao thiếu thì dừng hẳn</h2>
 *
 * Phông chuẩn của PDF (Helvetica, Times) không có dấu tiếng Việt: "Hợp đồng" in ra thành
 * "H?p ??ng" hoặc mất chữ, và một hợp đồng như thế vẫn được băm, lưu, ký như thật. Nên không
 * tìm thấy phông có dấu thì KHÔNG in — phát hành báo lỗi rõ ràng thay vì sinh ra một chứng từ
 * đọc không được.
 *
 * <h2>Thứ tự tìm</h2>
 *
 * <ol>
 *   <li>Classpath {@code fonts/contract/{Regular,Bold,Italic,BoldItalic}.ttf} — đường chính cho
 *       production: phông đi cùng bản build, máy chủ nào cũng in ra giống nhau;</li>
 *   <li>Thư mục {@code crm.contract-pdf.font-dir} với cùng bốn tên tệp;</li>
 *   <li>Phông hệ điều hành có đủ dấu tiếng Việt: Arial (Windows), DejaVu Sans / Noto Sans /
 *       Liberation Sans (Linux). Đây là đường cho máy dev, không nên dựa vào nó ở production
 *       vì hai máy chủ khác phông sẽ in ra hai bản trông khác nhau.</li>
 * </ol>
 *
 * Tệp được đọc một lần vào bộ nhớ rồi dùng lại cho mọi lần in.
 */
@Component
@Slf4j
public class PhongChuHopDong {

    /** Tên họ phông trong CSS của mẫu. */
    public static final String HO_PHONG = "HopDong";

    public enum Kieu { THUONG, DAM, NGHIENG, DAM_NGHIENG }

    public record TepPhong(Kieu kieu, byte[] noiDung) {
    }

    private static final String[] TEN_CHUAN = {"Regular.ttf", "Bold.ttf", "Italic.ttf", "BoldItalic.ttf"};

    /** Bộ phông hệ điều hành, mỗi bộ theo thứ tự thường / đậm / nghiêng / đậm nghiêng. */
    private static final List<String[]> PHONG_HE_THONG = List.of(
            new String[]{"C:/Windows/Fonts/arial.ttf", "C:/Windows/Fonts/arialbd.ttf",
                    "C:/Windows/Fonts/ariali.ttf", "C:/Windows/Fonts/arialbi.ttf"},
            new String[]{"/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Oblique.ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSans-BoldOblique.ttf"},
            new String[]{"/usr/share/fonts/dejavu/DejaVuSans.ttf",
                    "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf",
                    "/usr/share/fonts/dejavu/DejaVuSans-Oblique.ttf",
                    "/usr/share/fonts/dejavu/DejaVuSans-BoldOblique.ttf"},
            new String[]{"/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
                    "/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf",
                    "/usr/share/fonts/truetype/noto/NotoSans-Italic.ttf",
                    "/usr/share/fonts/truetype/noto/NotoSans-BoldItalic.ttf"},
            new String[]{"/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSans-Italic.ttf",
                    "/usr/share/fonts/truetype/liberation/LiberationSans-BoldItalic.ttf"});

    private final String thuMucCauHinh;
    private volatile List<TepPhong> daNap;

    public PhongChuHopDong(@Value("${crm.contract-pdf.font-dir:}") String thuMucCauHinh) {
        this.thuMucCauHinh = thuMucCauHinh;
    }

    /**
     * Các tệp phông, tối thiểu có kiểu {@link Kieu#THUONG}.
     *
     * @throws IllegalStateException khi không tìm thấy phông nào có dấu tiếng Việt
     */
    public List<TepPhong> tepPhong() {
        List<TepPhong> r = daNap;
        if (r == null) {
            synchronized (this) {
                if (daNap == null) daNap = napLanDau();
                r = daNap;
            }
        }
        return r;
    }

    private List<TepPhong> napLanDau() {
        List<TepPhong> tuClasspath = new ArrayList<>();
        for (int i = 0; i < TEN_CHUAN.length; i++) {
            ClassPathResource res = new ClassPathResource("fonts/contract/" + TEN_CHUAN[i]);
            if (!res.exists()) continue;
            try (InputStream in = res.getInputStream()) {
                tuClasspath.add(new TepPhong(Kieu.values()[i], in.readAllBytes()));
            } catch (IOException e) {
                throw new IllegalStateException("Không đọc được phông " + res.getPath(), e);
            }
        }
        if (coKieuThuong(tuClasspath)) {
            log.info("PDF hợp đồng: dùng phông đóng gói trong classpath fonts/contract/");
            return List.copyOf(tuClasspath);
        }

        if (thuMucCauHinh != null && !thuMucCauHinh.isBlank()) {
            Path dir = Path.of(thuMucCauHinh.trim());
            List<TepPhong> tuThuMuc = docBo(new String[]{
                    dir.resolve(TEN_CHUAN[0]).toString(), dir.resolve(TEN_CHUAN[1]).toString(),
                    dir.resolve(TEN_CHUAN[2]).toString(), dir.resolve(TEN_CHUAN[3]).toString()});
            if (coKieuThuong(tuThuMuc)) {
                log.info("PDF hợp đồng: dùng phông trong {}", dir);
                return tuThuMuc;
            }
            log.warn("PDF hợp đồng: crm.contract-pdf.font-dir={} không có {}", dir, TEN_CHUAN[0]);
        }

        for (String[] bo : PHONG_HE_THONG) {
            List<TepPhong> tuHeThong = docBo(bo);
            if (coKieuThuong(tuHeThong)) {
                log.warn("PDF hợp đồng: dùng phông hệ điều hành {}. Production nên đóng gói phông "
                        + "vào classpath fonts/contract/ để mọi máy chủ in giống nhau.", bo[0]);
                return tuHeThong;
            }
        }

        throw new IllegalStateException("Không tìm thấy phông chữ có dấu tiếng Việt để in hợp đồng. "
                + "Đặt Regular.ttf (và Bold/Italic/BoldItalic.ttf) vào classpath fonts/contract/ "
                + "hoặc trỏ crm.contract-pdf.font-dir tới thư mục chứa chúng.");
    }

    private static List<TepPhong> docBo(String[] duongDan) {
        List<TepPhong> out = new ArrayList<>();
        for (int i = 0; i < duongDan.length; i++) {
            Path p = Path.of(duongDan[i]);
            if (!Files.isRegularFile(p)) continue;
            try {
                out.add(new TepPhong(Kieu.values()[i], Files.readAllBytes(p)));
            } catch (IOException e) {
                log.warn("PDF hợp đồng: không đọc được {}: {}", p, e.getMessage());
            }
        }
        return List.copyOf(out);
    }

    private static boolean coKieuThuong(List<TepPhong> bo) {
        return bo.stream().anyMatch(t -> t.kieu() == Kieu.THUONG);
    }
}
