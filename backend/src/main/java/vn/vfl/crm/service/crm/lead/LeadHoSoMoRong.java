package vn.vfl.crm.service.crm.lead;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.exception.ProblemException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Hồ sơ mở rộng theo bước của khách (Progressive Profile, theo CRM v14 alpha-deploy).
 *
 * Danh sách ô (khoá, kiểu) nằm ở đây để backend chỉ nhận khoá biết trước; nhãn, lựa chọn,
 * bước (1 Lead · 2 Đủ để báo giá · 3 Dùng thử) và cách tính % đầy đủ nằm ở frontend
 * ({@code features/lead/hoSoMoRong.ts}) — backend không chặn bước nào theo %.
 *
 * Lưu ở {@code customers.profile_data} (theo KHÁCH, dùng lại cho cơ hội sau). Bốn ô có cột
 * riêng sẵn của customers thì ghi thẳng vào cột: gioiTinh → gender, ngaySinh → date_of_birth,
 * nguoiLienHeKhanCap → emergency_contact_name, sdtKhanCap → emergency_contact_phone.
 * Ô đồng ý (consent) lưu MỐC THỜI GIAN đồng ý; bỏ tích là xoá mốc.
 * Khoá {@value #NA} = {khoá: lý do} cho các ô "Không áp dụng".
 */
@Component
public class LeadHoSoMoRong {

    public static final String NA = "_na";

    enum Kieu { TEXT, SELECT, NUMBER, DATE, CONSENT }

    /** Khoá → kiểu. Giữ thứ tự khai báo (= thứ tự hiện trên màn). */
    static final Map<String, Kieu> TRUONG = new LinkedHashMap<>();

    static {
        // Bước 1 — Lead mới / đã liên hệ
        TRUONG.put("quocTich", Kieu.SELECT);
        TRUONG.put("gioiTinh", Kieu.SELECT);
        TRUONG.put("namSinh", Kieu.NUMBER);
        TRUONG.put("khuVuc", Kieu.TEXT);
        TRUONG.put("vanDe", Kieu.TEXT);
        TRUONG.put("thoiDiemBatDau", Kieu.TEXT);
        // Bước 2 — Đủ điều kiện báo giá
        TRUONG.put("ngheNghiep", Kieu.TEXT);
        TRUONG.put("loiSong", Kieu.SELECT);
        TRUONG.put("tinhTrangTap", Kieu.SELECT);
        TRUONG.put("kenhLienHe", Kieu.SELECT);
        TRUONG.put("congTy", Kieu.TEXT);
        TRUONG.put("lichLamViec", Kieu.TEXT);
        TRUONG.put("tungTapO", Kieu.TEXT);
        TRUONG.put("nguoiGioiThieu", Kieu.TEXT);
        TRUONG.put("banTapCung", Kieu.SELECT);
        TRUONG.put("soThichKhac", Kieu.TEXT);
        TRUONG.put("ghiChuTuVan", Kieu.TEXT);
        // Bước 3 — Dùng thử
        TRUONG.put("ngaySinh", Kieu.DATE);
        TRUONG.put("sucKhoe", Kieu.TEXT);
        TRUONG.put("nguoiLienHeKhanCap", Kieu.TEXT);
        TRUONG.put("sdtKhanCap", Kieu.TEXT);
        TRUONG.put("benhLy", Kieu.TEXT);
        TRUONG.put("dongYDieuKhoan", Kieu.CONSENT);
        TRUONG.put("dongYDuLieu", Kieu.CONSENT);
        /* 18/12/2026: guardian of a customer under 18, shown on the screen once the date of birth is under 18.
           Stored in the customers.guardian_* columns (V93), not counted in the completeness percentages. */
        TRUONG.put("giamHoHoTen", Kieu.TEXT);
        TRUONG.put("giamHoQuanHe", Kieu.TEXT);
        TRUONG.put("giamHoSdt", Kieu.TEXT);
        TRUONG.put("giamHoCccd", Kieu.TEXT);
    }

    /** Masked guardian ID number as read back: sending it unchanged keeps the stored number. */
    private static final String MASK = "••••";

    /** Ô bắt buộc — không đánh dấu "Không áp dụng" được. */
    static final Set<String> KHONG_NA = Set.of("dongYDieuKhoan", "dongYDuLieu");

    private static final Set<String> GIOI_TINH = Set.of("nam", "nu", "khac");
    private static final int TOI_DA_TEXT = 1000;
    private static final int TOI_DA_LY_DO = 300;
    private static final ZoneId VN = ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);

    private final ObjectMapper objectMapper;
    private final vn.vfl.crm.service.hr.PiiCipher pii;

    public LeadHoSoMoRong(ObjectMapper objectMapper, vn.vfl.crm.service.hr.PiiCipher pii) {
        this.objectMapper = objectMapper;
        this.pii = pii;
    }

    /** Hồ sơ mở rộng đang có của khách: giá trị từng ô (cả các ô nằm ở cột riêng) + ô N/A. */
    public Doc doc(Customer k) {
        Map<String, Object> json = docJson(k.getProfileData());
        Map<String, Object> giaTri = new LinkedHashMap<>();
        for (String key : TRUONG.keySet()) {
            Object v = switch (key) {
                case "gioiTinh" -> k.getGender();
                case "ngaySinh" -> k.getDateOfBirth() == null ? null : k.getDateOfBirth().toString();
                case "nguoiLienHeKhanCap" -> k.getEmergencyContactName();
                case "sdtKhanCap" -> k.getEmergencyContactPhone();
                case "giamHoHoTen" -> k.getGuardianName();
                case "giamHoQuanHe" -> k.getGuardianCustomerId() == null ? k.getGuardianRelation() : null;
                case "giamHoSdt" -> k.getGuardianPhone();
                case "giamHoCccd" -> {
                    String so = k.getGuardianIdNumberEncrypted() == null ? null : pii.giaiMa(k.getGuardianIdNumberEncrypted());
                    yield so == null || so.length() < 4 ? null : MASK + so.substring(so.length() - 4);
                }
                default -> json.get(key);
            };
            if (v != null && !(v instanceof String s && s.isBlank())) giaTri.put(key, v);
        }
        Map<String, String> na = new LinkedHashMap<>();
        if (json.get(NA) instanceof Map<?, ?> m) {
            m.forEach((a, b) -> {
                if (a != null && b != null && TRUONG.containsKey(a.toString())) na.put(a.toString(), b.toString());
            });
        }
        return new Doc(giaTri, na);
    }

    public record Doc(Map<String, Object> giaTri, Map<String, String> khongApDung) {}

    /**
     * Áp các ô gửi lên vào khách. Trả về các ô thực sự đổi: khoá → [cũ, mới] ở dạng chữ đọc
     * được (cho lịch sử thay đổi). Lỗi dữ liệu gom theo ô rồi ném một lần.
     */
    public Map<String, String[]> ap(Customer k, Map<String, Object> giaTri, Map<String, String> khongApDung) {
        Doc truoc = doc(k);
        Map<String, Object> json = docJson(k.getProfileData());
        @SuppressWarnings("unchecked")
        Map<String, Object> naMoi = json.get(NA) instanceof Map<?, ?> m
                ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
        ProblemException.Errors errors = new ProblemException.Errors();

        if (giaTri != null) {
            for (Map.Entry<String, Object> e : giaTri.entrySet()) {
                String key = e.getKey();
                Kieu kieu = TRUONG.get(key);
                if (kieu == null) {
                    errors.add(key, "Ô không có trong hồ sơ.");
                    continue;
                }
                Object v = e.getValue();
                String s = v == null ? null : LeadFlow.trimToNull(String.valueOf(v));
                try {
                    Object luu = switch (kieu) {
                        case CONSENT -> Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(s)
                                ? (truoc.giaTri().get(key) != null ? truoc.giaTri().get(key) : LeadFlow.iso(OffsetDateTime.now()))
                                : null;
                        case NUMBER -> s == null ? null : namSinh(s);
                        case DATE -> s == null ? null : ngay(s).toString();
                        case SELECT, TEXT -> {
                            if (s != null && s.length() > (kieu == Kieu.SELECT ? 100 : TOI_DA_TEXT)) {
                                throw new IllegalArgumentException("Tối đa " + (kieu == Kieu.SELECT ? 100 : TOI_DA_TEXT) + " ký tự.");
                            }
                            yield s;
                        }
                    };
                    ghiO(k, json, key, luu);
                    if (luu != null) naMoi.remove(key); // có giá trị thì không còn "Không áp dụng"
                } catch (IllegalArgumentException ex) {
                    errors.add(key, ex.getMessage());
                }
            }
        }
        if (khongApDung != null) {
            for (Map.Entry<String, String> e : khongApDung.entrySet()) {
                String key = e.getKey();
                if (!TRUONG.containsKey(key)) {
                    errors.add(key, "Ô không có trong hồ sơ.");
                    continue;
                }
                String lyDo = LeadFlow.trimToNull(e.getValue());
                if (lyDo == null) {
                    naMoi.remove(key);
                } else if (KHONG_NA.contains(key)) {
                    errors.add(key, "Ô này bắt buộc, không đánh dấu Không áp dụng được.");
                } else if (lyDo.length() > TOI_DA_LY_DO) {
                    errors.add(key, "Lý do tối đa " + TOI_DA_LY_DO + " ký tự.");
                } else {
                    naMoi.put(key, lyDo);
                }
            }
        }
        // A relation needs a guardian: a typed name or a linked profile (ck_customers_guardian).
        if (k.getGuardianRelation() != null && k.getGuardianName() == null && k.getGuardianCustomerId() == null) {
            errors.add("giamHoHoTen", "Nhập họ tên người giám hộ.");
        }
        errors.throwIfAny("Hồ sơ chưa hợp lệ.");

        if (naMoi.isEmpty()) json.remove(NA);
        else json.put(NA, naMoi);
        k.setProfileData(ghiJson(json));

        Doc sau = doc(k);
        Map<String, String[]> doi = new LinkedHashMap<>();
        for (String key : TRUONG.keySet()) {
            String a = hienThi(key, truoc.giaTri().get(key), truoc.khongApDung().get(key));
            String b = hienThi(key, sau.giaTri().get(key), sau.khongApDung().get(key));
            if (!java.util.Objects.equals(a, b)) doi.put(key, new String[]{a, b});
        }
        return doi;
    }

    private void ghiO(Customer k, Map<String, Object> json, String key, Object v) {
        switch (key) {
            case "gioiTinh" -> {
                if (v != null && !GIOI_TINH.contains(v.toString())) throw new IllegalArgumentException("Giá trị lạ.");
                k.setGender((String) v);
            }
            case "ngaySinh" -> k.setDateOfBirth(v == null ? null : LocalDate.parse(v.toString()));
            case "nguoiLienHeKhanCap" -> {
                if (v != null && v.toString().length() > 150) throw new IllegalArgumentException("Tối đa 150 ký tự.");
                k.setEmergencyContactName((String) v);
            }
            case "sdtKhanCap" -> {
                String sdt = v == null ? null : LeadFlow.chuanHoaSdt(v.toString());
                if (sdt != null && !LeadFlow.sdtHopLe(sdt)) throw new IllegalArgumentException("SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.");
                k.setEmergencyContactPhone(sdt);
            }
            case "giamHoHoTen" -> {
                if (v != null && v.toString().length() > 150) throw new IllegalArgumentException("Tối đa 150 ký tự.");
                k.setGuardianName((String) v);
            }
            case "giamHoQuanHe" -> {
                if (v != null && v.toString().length() > 30) throw new IllegalArgumentException("Tối đa 30 ký tự.");
                if (k.getGuardianCustomerId() == null) k.setGuardianRelation((String) v);
            }
            case "giamHoSdt" -> {
                String sdt = v == null ? null : LeadFlow.chuanHoaSdt(v.toString());
                if (sdt != null && !LeadFlow.sdtHopLe(sdt)) throw new IllegalArgumentException("SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.");
                k.setGuardianPhone(sdt);
            }
            case "giamHoCccd" -> {
                if (v != null && v.toString().startsWith(MASK)) return; // unchanged
                String so = v == null ? null : vn.vfl.crm.service.customer.HoSoKhachService.normalizeIdNumber(v.toString());
                if (so != null && !vn.vfl.crm.service.customer.HoSoKhachService.isValidIdNumber(so)) {
                    throw new IllegalArgumentException(vn.vfl.crm.service.customer.HoSoKhachService.MSG_ID_NUMBER);
                }
                k.setGuardianIdNumberEncrypted(so == null ? null : pii.maHoa(so));
            }
            default -> {
                if (v == null) json.remove(key);
                else json.put(key, v);
            }
        }
    }

    private static int namSinh(String s) {
        try {
            int n = Integer.parseInt(s);
            int nay = LocalDate.now(VN).getYear();
            if (n < 1900 || n > nay) throw new IllegalArgumentException("Năm sinh từ 1900 đến " + nay + ".");
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Năm sinh phải là số.");
        }
    }

    private static LocalDate ngay(String s) {
        try {
            LocalDate d = LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
            if (d.isAfter(LocalDate.now(VN))) throw new IllegalArgumentException("Ngày ở tương lai.");
            return d;
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Ngày phải có dạng YYYY-MM-DD.");
        }
    }

    private static final DateTimeFormatter NGAY_VN = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Chữ đọc được cho lịch sử thay đổi. */
    private static String hienThi(String key, Object v, String na) {
        if (na != null) return "Không áp dụng — " + na;
        if (v == null) return null;
        Kieu kieu = TRUONG.get(key);
        if (kieu == Kieu.CONSENT) {
            try {
                return "Đã đồng ý " + OffsetDateTime.parse(v.toString()).atZoneSameInstant(VN).format(NGAY_VN);
            } catch (DateTimeParseException e) {
                return "Đã đồng ý";
            }
        }
        if (kieu == Kieu.DATE) {
            try {
                return LocalDate.parse(v.toString()).format(NGAY_VN);
            } catch (DateTimeParseException e) {
                return v.toString();
            }
        }
        if ("gioiTinh".equals(key)) {
            return switch (v.toString()) {
                case "nam" -> "Nam";
                case "nu" -> "Nữ";
                case "khac" -> "Khác";
                default -> v.toString();
            };
        }
        return v.toString();
    }

    private Map<String, Object> docJson(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            Map<String, Object> m = objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
            return m == null ? new LinkedHashMap<>() : m;
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String ghiJson(Map<String, Object> m) {
        try {
            return objectMapper.writeValueAsString(m);
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được hồ sơ mở rộng", e);
        }
    }
}
