package vn.vfl.crm.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.vfl.crm.service.ungdung.UngDungDanhTinh;

import java.io.IOException;

/**
 * Xác thực token của Mini App, CHỈ trên {@code /api/v1/ung-dung/**}. Token này ký bằng khoá riêng nên
 * {@link JwtAuthenticationFilter} không nhận: nó không gọi được API CRM.
 */
@Component
public class UngDungAuthFilter extends OncePerRequestFilter {

    /** Thuộc tính request mang {@link UngDungDanhTinh.NguoiDung}. */
    public static final String ATTR_NGUOI_DUNG = "crm.ungDung.nguoiDung";

    /* ObjectProvider như JwtAuthenticationFilter: lát @WebMvcTest không nạp service. */
    private final ObjectProvider<UngDungDanhTinh> danhTinh;

    public UngDungAuthFilter(ObjectProvider<UngDungDanhTinh> danhTinh) {
        this.danhTinh = danhTinh;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/v1/ung-dung/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        UngDungDanhTinh service = danhTinh.getIfAvailable();
        if (service != null && header != null && header.startsWith("Bearer ")) {
            service.xacThuc(header.substring(7)).ifPresent(phien -> {
                request.setAttribute(ATTR_NGUOI_DUNG, phien.nguoiDung());
                SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                        phien.principal(), null, phien.principal().getAuthorities()));
            });
        }
        chain.doFilter(request, response);
    }
}
