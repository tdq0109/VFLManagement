package vn.vfl.crm.controller.thongbao;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.service.thongbao.ThongBaoService;

import java.util.Map;

/** Chuông thông báo (SYS-05): hộp việc của người đang đăng nhập. */
@RestController
@RequestMapping("/api/v1/thong-bao")
public class ThongBaoController {

    private final ThongBaoService service;

    public ThongBaoController(ThongBaoService service) {
        this.service = service;
    }

    @GetMapping
    public ThongBaoService.HopThu hopThu(@RequestParam(defaultValue = "false") boolean caDaXuLy,
                                        @RequestParam(defaultValue = "50") int gioiHan) {
        return service.hopThu(caDaXuLy, gioiHan);
    }

    @PostMapping("/{id}/da-doc")
    public void daDoc(@PathVariable Long id) {
        service.daDoc(id);
    }

    @PostMapping("/doc-het")
    public Map<String, Integer> docHet() {
        return Map.of("soDong", service.docHet());
    }
}
