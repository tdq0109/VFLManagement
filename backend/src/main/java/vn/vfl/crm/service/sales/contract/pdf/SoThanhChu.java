package vn.vfl.crm.service.sales.contract.pdf;

/**
 * Đọc số tiền VND thành chữ cho dòng "Bằng chữ" trên hợp đồng.
 *
 * <p>Theo cách đọc thông dụng trên chứng từ: "lẻ" cho hàng chục bằng 0 ({@code 105} → "một
 * trăm lẻ năm"), "mốt" cho 1 sau hàng chục từ 20 ({@code 21} → "hai mươi mốt"), "lăm" cho 5
 * sau hàng chục ({@code 15} → "mười lăm"), và "không trăm" khi một nhóm nghìn đứng sau nhóm
 * lớn hơn ({@code 1 005 000} → "một triệu không trăm lẻ năm nghìn").
 */
public final class SoThanhChu {

    private static final String[] SO = {
            "không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"};
    private static final String[] NHOM = {"", "nghìn", "triệu", "tỷ"};

    private SoThanhChu() {
    }

    /** {@code 1250000} → "Một triệu hai trăm năm mươi nghìn đồng". */
    public static String dong(long soTien) {
        if (soTien < 0) {
            return "Âm " + viThuong(dong(-soTien));
        }
        String chu = doc(soTien);
        return Character.toUpperCase(chu.charAt(0)) + chu.substring(1) + " đồng";
    }

    static String doc(long n) {
        if (n == 0) return SO[0];
        StringBuilder sb = new StringBuilder();
        /* Chia thành các khối tỷ: 1 234 567 890 123 = "một nghìn hai trăm ba mươi tư tỷ ...".
           Tiếng Việt lặp lại "tỷ" thay vì có đơn vị lớn hơn. */
        long ty = n / 1_000_000_000L;
        long duoiTy = n % 1_000_000_000L;
        if (ty > 0) {
            sb.append(doc(ty)).append(" tỷ");
        }
        if (duoiTy > 0) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(docDuoiTy(duoiTy, ty > 0));
        }
        return sb.toString();
    }

    private static String docDuoiTy(long n, boolean coNhomTruoc) {
        int[] nhom = {(int) (n % 1000), (int) (n / 1000 % 1000), (int) (n / 1_000_000 % 1000)};
        StringBuilder sb = new StringBuilder();
        boolean daCo = coNhomTruoc;
        for (int i = 2; i >= 0; i--) {
            if (nhom[i] == 0) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(docBaSo(nhom[i], daCo));
            if (!NHOM[i].isEmpty()) sb.append(' ').append(NHOM[i]);
            daCo = true;
        }
        return sb.toString();
    }

    /** Một nhóm ba chữ số. {@code day} = đã có nhóm lớn hơn đứng trước, nên phải đọc đủ "không trăm". */
    private static String docBaSo(int n, boolean day) {
        int tram = n / 100;
        int chuc = n / 10 % 10;
        int donVi = n % 10;
        StringBuilder sb = new StringBuilder();
        if (tram > 0 || day) {
            sb.append(SO[tram]).append(" trăm");
        }
        if (chuc == 0) {
            if (donVi > 0) {
                if (!sb.isEmpty()) sb.append(" lẻ ");
                sb.append(SO[donVi]);
            }
            return sb.toString();
        }
        if (!sb.isEmpty()) sb.append(' ');
        if (chuc == 1) {
            sb.append("mười");
        } else {
            sb.append(SO[chuc]).append(" mươi");
        }
        if (donVi == 0) return sb.toString();
        sb.append(' ');
        if (donVi == 1 && chuc > 1) sb.append("mốt");
        else if (donVi == 5) sb.append("lăm");
        else if (donVi == 4 && chuc > 1) sb.append("tư");
        else sb.append(SO[donVi]);
        return sb.toString();
    }

    private static String viThuong(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
}
