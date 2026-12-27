package br.com.acerto.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import br.com.acerto.auth.AccessLinkAdminController.ShownLink;
import br.com.acerto.auth.ClientLogins;
import br.com.acerto.auth.SecurityConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(ClientController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = "ADMIN")
class ClientControllerTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClientService clientService;

    @MockitoBean
    private ClientLogins clientLogins;

    private static Client client(String name, String phone) {
        Client client = Client.create(name, phone);
        ReflectionTestUtils.setField(client, "id", ID);
        return client;
    }

    @Test
    @DisplayName("Lists clients with edit link and deactivate action")
    void listsClients() throws Exception {
        when(clientService.list()).thenReturn(List.of(client("Jane Doe", "11999990000")));

        mvc.perform(get("/admin/clients"))
                .andExpect(status().isOk())
                .andExpect(view().name("clients/list"))
                .andExpect(content().string(containsString("href=\"/admin/clients\" aria-current=\"page\"")))
                .andExpect(content().string(containsString("Jane Doe")))
                .andExpect(content().string(containsString("/admin/clients/" + ID + "/edit")))
                .andExpect(content().string(containsString("/admin/clients/" + ID + "/deactivate")));
    }

    @Test
    @DisplayName("Shows who can log in, and offers an access link or a new-password link")
    void showsLogins() throws Exception {
        when(clientService.list()).thenReturn(List.of(client("Jane Doe", "11999990000")));

        mvc.perform(get("/admin/clients"))
                .andExpect(content().string(containsString("Sem acesso")))
                .andExpect(content().string(containsString("/admin/clients/" + ID + "/access-link")))
                .andExpect(content().string(containsString("Gerar link de acesso")));

        when(clientLogins.emailsByClient(List.of(ID))).thenReturn(Map.of(ID, "jane@example.com"));
        mvc.perform(get("/admin/clients"))
                .andExpect(content().string(containsString("jane@example.com")))
                .andExpect(content().string(containsString("Gerar link de nova senha")));
    }

    @Test
    @DisplayName("Shows an access link just issued, with its expiry")
    void showsIssuedLink() throws Exception {
        when(clientService.list()).thenReturn(List.of(client("Jane Doe", "11999990000")));
        ShownLink link = new ShownLink("Jane Doe", "http://localhost/access/tok3n",
                LocalDateTime.of(2026, 12, 21, 10, 0), false, "https://wa.me/5511999990000?text=Oi");

        mvc.perform(get("/admin/clients").flashAttr("accessLink", link))
                .andExpect(content().string(containsString("value=\"http://localhost/access/tok3n\"")))
                .andExpect(content().string(containsString("21/12/2026 10:00")))
                .andExpect(content().string(containsString("data-copies=\"access-link\"")))
                .andExpect(content().string(containsString("href=\"https://wa.me/5511999990000?text=Oi\"")));
    }

    @Test
    @DisplayName("Shows an empty-state message when there are no clients")
    void listsNoClients() throws Exception {
        when(clientService.list()).thenReturn(List.of());

        mvc.perform(get("/admin/clients"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nenhum cliente cadastrado.")));
    }

    @Test
    @DisplayName("Shows an empty registration form")
    void showsNewForm() throws Exception {
        mvc.perform(get("/admin/clients/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("clients/form"))
                .andExpect(content().string(containsString("href=\"/admin/clients\" aria-current=\"page\"")))
                .andExpect(model().attributeExists("form"))
                .andExpect(model().attributeDoesNotExist("clientId"))
                .andExpect(content().string(containsString("Novo cliente")));
    }

    @Test
    @DisplayName("Registers a valid client and redirects to the list")
    void createsClient() throws Exception {
        mvc.perform(post("/admin/clients").with(csrf())
                        .param("name", "Jane Doe")
                        .param("phone", "(11) 99999-0000"))
                .andExpect(redirectedUrl("/admin/clients"))
                .andExpect(flash().attribute("message", "Cliente cadastrado"));

        verify(clientService).register("Jane Doe", "(11) 99999-0000");
    }

    @Test
    @DisplayName("Rejects blank fields without calling the service")
    void rejectsBlankFields() throws Exception {
        mvc.perform(post("/admin/clients").with(csrf())
                        .param("name", " ")
                        .param("phone", ""))
                .andExpect(status().isOk())
                .andExpect(view().name("clients/form"))
                .andExpect(content().string(containsString("href=\"/admin/clients\" aria-current=\"page\"")))
                .andExpect(model().attributeHasFieldErrors("form", "name", "phone"));

        verify(clientService, never()).register(anyString(), anyString());
    }

    @Test
    @DisplayName("Rejects a phone without digits without calling the service")
    void rejectsPhoneWithoutDigits() throws Exception {
        mvc.perform(post("/admin/clients").with(csrf())
                        .param("name", "Jane Doe")
                        .param("phone", "abc"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrorCode("form", "phone", "Pattern"));

        verify(clientService, never()).register(anyString(), anyString());
    }

    @Test
    @DisplayName("Shows a duplicate phone as an error on the phone field")
    void rejectsDuplicatePhoneOnCreate() throws Exception {
        when(clientService.register(anyString(), anyString()))
                .thenThrow(new DuplicatePhoneException("11999990000"));

        mvc.perform(post("/admin/clients").with(csrf())
                        .param("name", "Jane Doe")
                        .param("phone", "11999990000"))
                .andExpect(status().isOk())
                .andExpect(view().name("clients/form"))
                .andExpect(content().string(containsString("href=\"/admin/clients\" aria-current=\"page\"")))
                .andExpect(model().attributeHasFieldErrorCode("form", "phone", "duplicate"))
                .andExpect(content().string(containsString("Já existe um cliente com este telefone")));
    }

    @Test
    @DisplayName("Shows the edit form prefilled and posting to the update route")
    void showsEditForm() throws Exception {
        when(clientService.get(ID)).thenReturn(client("Jane Doe", "11999990000"));

        mvc.perform(get("/admin/clients/{id}/edit", ID))
                .andExpect(status().isOk())
                .andExpect(view().name("clients/form"))
                .andExpect(content().string(containsString("href=\"/admin/clients\" aria-current=\"page\"")))
                .andExpect(model().attribute("clientId", ID))
                .andExpect(content().string(containsString("Editar cliente")))
                .andExpect(content().string(containsString("value=\"Jane Doe\"")))
                .andExpect(content().string(containsString("action=\"/admin/clients/" + ID + "\"")));
    }

    @Test
    @DisplayName("Returns 404 when editing a client that does not exist")
    void returnsNotFoundForUnknownClient() throws Exception {
        when(clientService.get(ID)).thenThrow(new ClientNotFoundException(ID));

        mvc.perform(get("/admin/clients/{id}/edit", ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Updates a client and redirects to the list")
    void updatesClient() throws Exception {
        mvc.perform(post("/admin/clients/{id}", ID).with(csrf())
                        .param("name", "Jane Smith")
                        .param("phone", "11999990000"))
                .andExpect(redirectedUrl("/admin/clients"))
                .andExpect(flash().attribute("message", "Cliente atualizado"));

        verify(clientService).update(ID, "Jane Smith", "11999990000");
    }

    @Test
    @DisplayName("Keeps the edit mode when the update has a duplicate phone")
    void rejectsDuplicatePhoneOnUpdate() throws Exception {
        when(clientService.update(any(), anyString(), anyString()))
                .thenThrow(new DuplicatePhoneException("11999990000"));

        mvc.perform(post("/admin/clients/{id}", ID).with(csrf())
                        .param("name", "Jane Doe")
                        .param("phone", "11999990000"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("clientId", ID))
                .andExpect(model().attributeHasFieldErrorCode("form", "phone", "duplicate"))
                .andExpect(content().string(containsString("Editar cliente")));
    }

    @Test
    @DisplayName("Returns 404 when updating a client that does not exist")
    void returnsNotFoundWhenUpdatingUnknownClient() throws Exception {
        doThrow(new ClientNotFoundException(ID)).when(clientService).update(any(), anyString(), anyString());

        mvc.perform(post("/admin/clients/{id}", ID).with(csrf())
                        .param("name", "Jane Doe")
                        .param("phone", "11999990000"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Deactivates a client and redirects to the list")
    void deactivatesClient() throws Exception {
        mvc.perform(post("/admin/clients/{id}/deactivate", ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/clients"))
                .andExpect(flash().attribute("message", "Cliente desativado"));

        verify(clientService).deactivate(ID);
    }

    @Test
    @DisplayName("Activates a client and redirects to the list")
    void activatesClient() throws Exception {
        mvc.perform(post("/admin/clients/{id}/activate", ID).with(csrf()))
                .andExpect(redirectedUrl("/admin/clients"))
                .andExpect(flash().attribute("message", "Cliente reativado"));

        verify(clientService).activate(ID);
    }

    @Test
    @DisplayName("Rejects a POST without a CSRF token")
    void rejectsPostWithoutCsrf() throws Exception {
        mvc.perform(post("/admin/clients/{id}/deactivate", ID))
                .andExpect(status().isForbidden());

        verify(clientService, never()).deactivate(any());
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Sends an anonymous visitor to the login page")
    void redirectsAnonymousToLogin() throws Exception {
        mvc.perform(get("/admin/clients").accept(MediaType.TEXT_HTML))
                .andExpect(redirectedUrl("/login"));

        verify(clientService, never()).list();
    }
}
