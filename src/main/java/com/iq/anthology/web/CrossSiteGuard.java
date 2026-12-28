package com.iq.anthology.web;

import com.iq.anthology.support.DomainException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 다른 사이트에서 보낸 상태 변경 요청(POST 등)을 받지 않는다.
 *
 * <p>출입증 쿠키는 SameSite=Lax라 다른 사이트의 POST에 실리지 않는다. 하지만 쿠키 없이도 되는 요청(참여하기 등)은
 * 응답의 Set-Cookie로 이 브라우저의 출입증을 덮어쓸 수 있다. 그래서 브라우저가 붙여 주는 출처를 보고 가린다.
 */
@Component
public class CrossSiteGuard implements HandlerInterceptor, WebMvcConfigurer {

    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!READS.contains(request.getMethod()) && fromAnotherSite(request)) {
            throw DomainException.forbidden("다른 사이트에서 보낸 요청은 받지 않아요. 덕후감 화면에서 다시 해 주세요.");
        }
        return true;
    }

    static boolean fromAnotherSite(HttpServletRequest request) {
        String site = request.getHeader("Sec-Fetch-Site");
        if (site != null) {
            return !site.equals("same-origin") && !site.equals("none");
        }
        // Sec-Fetch-Site를 보내지 않는 오래된 브라우저는 Origin의 호스트가 우리와 같은지 본다
        String origin = request.getHeader("Origin");
        if (origin == null) {
            return false; // 브라우저가 아닌 호출이다. 덮어쓸 남의 쿠키 저장소가 없다
        }
        try {
            return !request.getServerName().equalsIgnoreCase(URI.create(origin).getHost());
        } catch (IllegalArgumentException e) {
            return true;
        }
    }
}
