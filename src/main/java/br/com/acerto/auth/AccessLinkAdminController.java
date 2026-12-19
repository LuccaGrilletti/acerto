package br.com.acerto.auth;

import br.com.acerto.auth.AccessLinkService.IssuedLink;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * The admin issues an access link from the client list and sends it over WhatsApp (ADR-0010).
 * The link is shown once, right after issuing; only its hash is stored.
 */
@Controller
@RequestMapping("/admin/clients/{clientId}/access-link")
@RequiredArgsConstructor
public class AccessLinkAdminController {

    private static final String REDIRECT_TO_LIST = "redirect:/admin/clients";

    private final AccessLinkService service;

    /** The link shown on the client list: the full URL to copy, and when it stops working. */
    public record ShownLink(UUID clientId, String url, LocalDateTime expiresAt, boolean passwordReset) {
    }

    @PostMapping
    String issue(@PathVariable UUID clientId, RedirectAttributes redirect) {
        try {
            IssuedLink link = service.issue(clientId);
            String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                    .path("/access/{token}")
                    .buildAndExpand(link.token())
                    .toUriString();
            redirect.addFlashAttribute("accessLink",
                    new ShownLink(clientId, url, link.expiresAt(), link.passwordReset()));
        } catch (InactiveClientException e) {
            redirect.addFlashAttribute("error", "Reative o cliente antes de gerar um link de acesso");
        }
        return REDIRECT_TO_LIST;
    }
}
