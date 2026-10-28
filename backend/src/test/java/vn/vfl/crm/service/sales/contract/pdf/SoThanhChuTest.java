package vn.vfl.crm.service.sales.contract.pdf;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class SoThanhChuTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0|không",
            "5|năm",
            "10|mười",
            "15|mười lăm",
            "21|hai mươi mốt",
            "24|hai mươi tư",
            "105|một trăm lẻ năm",
            "110|một trăm mười",
            "1005000|một triệu không trăm lẻ năm nghìn",
            "12000000|mười hai triệu",
            "14500000|mười bốn triệu năm trăm nghìn",
            "1000000000|một tỷ",
            "2000050000|hai tỷ không trăm năm mươi nghìn",
    })
    void doc(long so, String chu) {
        assertThat(SoThanhChu.doc(so)).isEqualTo(chu);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "12000000|Mười hai triệu đồng",
            "0|Không đồng",
    })
    void dongVietHoaVaCoDonVi(long so, String chu) {
        assertThat(SoThanhChu.dong(so)).isEqualTo(chu);
    }
}
