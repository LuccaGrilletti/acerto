package br.com.acerto.auth;

import br.com.acerto.auth.AccessLinkService.IssuedLink;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientService;
import br.com.acerto.client.WhatsApp;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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

    private static final DateTimeFormatter EXPIRY = DateTimeFormatter.ofPattern("dd/MM 'às' HH:mm");

    private final AccessLinkService service;
    private final ClientService clients;

    /**
     * The link shown on the client list: the full URL to copy, when it stops working, and the
     * WhatsApp conversation with the client where it goes.
     */
    public record ShownLink(String clientName, String url, LocalDateTime expiresAt, boolean passwordReset,
                            String whatsAppUrl) {
    }

    @PostMapping
    String issue(@PathVariable UUID clientId, RedirectAttributes redirect) {
        try {
            IssuedLink link = service.issue(clientId);
            String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                    .path("/access/{token}")
                    .buildAndExpand(link.token())
                    .toUriString();
            Client client = clients.get(clientId);
            redirect.addFlashAttribute("accessLink", new ShownLink(client.getName(), url, link.expiresAt(),
                    link.passwordReset(), WhatsApp.linkTo(client.getPhone(), message(client, url, link))));
        } catch (InactiveClientException e) {
            redirect.addFlashAttribute("error", "Reative o cliente antes de gerar um link de acesso");
        }
        return REDIRECT_TO_LIST;
    }

    private static String message(Client client, String url, IssuedLink link) {
        return "Oi, %s! Use este link para %s: %s%nEle funciona uma vez e vale até %s.".formatted(client.getName(),
                link.passwordReset() ? "definir uma nova senha" : "criar o seu login e fazer pedidos",
                url, link.expiresAt().format(EXPIRY)).replace("\r\n", "\n");
    }
}
