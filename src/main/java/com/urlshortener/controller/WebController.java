package com.urlshortener.controller;

import com.urlshortener.repository.UserRepository;
import com.urlshortener.service.UrlService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class WebController {

    private final UrlService urlService;
    private final UserRepository userRepository;

    @GetMapping("/")
    public String home(Model model, Authentication authentication) {
        model.addAttribute("isAuthenticated", isAuthenticated(authentication));
        return "index";
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model, Authentication authentication) {
        if (!isAuthenticated(authentication)) {
            return "redirect:/";
        }
        Long userId = userRepository.findByEmail(authentication.getName())
                .map(u -> u.getId())
                .orElse(null);

        if (userId != null) {
            model.addAttribute("urls", urlService.getUserUrls(userId));
        }
        model.addAttribute("email", authentication.getName());
        return "dashboard";
    }

    private boolean isAuthenticated(Authentication auth) {
        return auth != null && auth.isAuthenticated()
                && !"anonymousUser".equals(auth.getPrincipal());
    }
}
