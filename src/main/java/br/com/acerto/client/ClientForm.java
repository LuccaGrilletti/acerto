package br.com.acerto.client;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ClientForm {

    @NotBlank(message = "Informe o nome")
    @Size(max = 120, message = "Nome muito longo")
    private String name;

    @NotBlank(message = "Informe o telefone")
    @Size(max = 25, message = "Telefone muito longo")
    @Pattern(regexp = ".*\\d.*", message = "O telefone precisa ter números")
    private String phone;

    static ClientForm from(Client client) {
        ClientForm form = new ClientForm();
        form.setName(client.getName());
        form.setPhone(client.getPhone());
        return form;
    }
}
