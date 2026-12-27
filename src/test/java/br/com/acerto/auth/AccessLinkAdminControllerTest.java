package br.com.acerto.auth;

import br.com.acerto.auth.AccessLinkAdminController.ShownLink;
import br.com.acerto.auth.AccessLinkService.IssuedLink;
import br.com.acerto.client.Client;
import br.com.acerto.client.ClientService;
import br.com.acerto.client.WhatsApp;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AccessLinkAdminController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = "ADMIN")
class AccessLinkAdminControllerTest {

    private static final UUID CLIENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDateTime EXPIRES = LocalDateTime.of(2026, 12, 21, 10, 0);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AccessLinkService service;

    @MockitoBean
    private ClientService clients;

    @Test
    @DisplayName("Issues a link and shows its full URL once on the client list")
    void issues() throws Exception {
        when(service.issue(CLIENT_ID)).thenReturn(new IssuedLink("tok3n", EXPIRES, false));
        when(clients.get(CLIENT_ID)).thenReturn(Client.create("Jane Doe", "(11) 99999-0000"));
        String message = """
                Oi, Jane Doe! Use este link para criar o seu login e fazer pedidos: http://localhost/access/tok3n
                Ele funciona uma vez e vale até 21/12 às 10:00.""";

        mvc.perform(post("/admin/clients/{id}/access-link", CLIENT_ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/clients"))
                .andExpect(flash().attribute("accessLink",
                        new ShownLink("Jane Doe", "http://localhost/access/tok3n", EXPIRES, false,
                                WhatsApp.linkTo("11999990000", message))));
    }

    @Test
    @DisplayName("Explains that a deactivated client must be reactivated first")
    void inactiveClient() throws Exception {
        when(service.issue(CLIENT_ID)).thenThrow(new InactiveClientException(CLIENT_ID));

        mvc.perform(post("/admin/clients/{id}/access-link", CLIENT_ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/clients"))
                .andExpect(flash().attributeExists("error"))
                .andExpect(flash().attributeCount(1));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    @DisplayName("A customer cannot issue links")
    void customerForbidden() throws Exception {
        mvc.perform(post("/admin/clients/{id}/access-link", CLIENT_ID).with(csrf()))
                .andExpect(status().isForbidden());
        verify(service, never()).issue(any());
    }
}
