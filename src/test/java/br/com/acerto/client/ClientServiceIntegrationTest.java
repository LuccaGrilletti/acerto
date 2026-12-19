package br.com.acerto.client;

import br.com.acerto.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs ClientService against a real PostgreSQL (Flyway schema included), because the
 * duplicate-phone translation depends on the database's unique constraint.
 * Not @Transactional on purpose: a constraint violation aborts the transaction in
 * PostgreSQL, so each test commits for real and the table is cleaned before each one.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class ClientServiceIntegrationTest {

    @Autowired
    private ClientService service;

    @Autowired
    private ClientRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanTable() {
        // Account entries reference clients and cannot be deleted (append-only), so TRUNCATE.
        jdbc.execute("TRUNCATE clients CASCADE");
    }

    @Test
    @DisplayName("Registers a client and persists it with the phone normalized")
    void registersClient() {
        Client created = service.register("Jane Doe", "(11) 99999-0000");

        assertNotNull(created.getId());
        Client stored = service.get(created.getId());
        assertEquals("Jane Doe", stored.getName());
        assertEquals("11999990000", stored.getPhone());
        assertTrue(stored.isActive());
    }

    @Test
    @DisplayName("Rejects registering a phone that already exists, even with different formatting")
    void rejectsDuplicatePhoneOnRegister() {
        service.register("Jane Doe", "11999990000");

        assertThrows(DuplicatePhoneException.class,
                () -> service.register("John Doe", "(11) 99999-0000"));
        assertEquals(1, repository.count());
    }

    @Test
    @DisplayName("Rejects updating a client to a phone owned by another client")
    void rejectsDuplicatePhoneOnUpdate() {
        service.register("Jane Doe", "11999990000");
        Client john = service.register("John Doe", "11888880000");

        assertThrows(DuplicatePhoneException.class,
                () -> service.update(john.getId(), "John Doe", "11999990000"));
        assertEquals("11888880000", service.get(john.getId()).getPhone());
    }

    @Test
    @DisplayName("Updates name and phone, keeping the client's own phone allowed")
    void updatesClient() {
        Client jane = service.register("Jane Doe", "11999990000");

        service.update(jane.getId(), "Jane Smith", "11999990000");

        Client stored = service.get(jane.getId());
        assertEquals("Jane Smith", stored.getName());
        assertEquals("11999990000", stored.getPhone());
    }

    @Test
    @DisplayName("Persists deactivation and reactivation")
    void deactivatesAndActivates() {
        UUID id = service.register("Jane Doe", "11999990000").getId();

        service.deactivate(id);
        assertFalse(service.get(id).isActive());

        service.activate(id);
        assertTrue(service.get(id).isActive());
    }

    @Test
    @DisplayName("Throws ClientNotFoundException for an unknown id")
    void throwsForUnknownClient() {
        UUID unknown = UUID.randomUUID();

        assertThrows(ClientNotFoundException.class, () -> service.get(unknown));
        assertThrows(ClientNotFoundException.class, () -> service.deactivate(unknown));
        assertThrows(ClientNotFoundException.class,
                () -> service.update(unknown, "Jane Doe", "11999990000"));
    }

    @Test
    @DisplayName("Lists clients ordered by name")
    void listsOrderedByName() {
        service.register("Maria", "11000000003");
        service.register("Ana", "11000000001");
        service.register("Carlos", "11000000002");

        List<String> names = service.list().stream().map(Client::getName).toList();

        assertEquals(List.of("Ana", "Carlos", "Maria"), names);
    }
}
