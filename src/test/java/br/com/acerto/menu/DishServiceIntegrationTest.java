package br.com.acerto.menu;

import br.com.acerto.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs DishService against a real PostgreSQL, because the duplicate-name translation and the
 * option collection mapping depend on the Flyway schema. Not @Transactional for the same reason
 * as ClientServiceIntegrationTest: a constraint violation aborts the PostgreSQL transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "ADMIN")
class DishServiceIntegrationTest {

    private static final BigDecimal SMALL = new BigDecimal("20.00");
    private static final BigDecimal LARGE = new BigDecimal("25.00");

    @Autowired
    private DishService service;

    @Autowired
    private DishRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanTables() {
        // Menus reference dishes, so they go too (CASCADE also clears offerings and options).
        jdbc.execute("TRUNCATE weekly_menus, dishes CASCADE");
    }

    @Test
    @DisplayName("Registers a dish with its options and reads it back")
    void registersDish() {
        Dish created = service.register("Nhoque", "Ao sugo", SMALL, LARGE,
                Set.of(DishOption.WITHOUT_BEANS, DishOption.PROTEIN_ONLY));

        assertNotNull(created.getId());
        Dish stored = service.get(created.getId());
        assertEquals("Nhoque", stored.getName());
        assertEquals("Ao sugo", stored.getDescription());
        assertEquals(SMALL, stored.getPriceSmall());
        assertEquals(LARGE, stored.getPriceLarge());
        assertEquals(Set.of(DishOption.WITHOUT_BEANS, DishOption.PROTEIN_ONLY), stored.getOptions());
        assertTrue(stored.isActive());
    }

    @Test
    @DisplayName("Rejects a name that already exists, ignoring letter case")
    void rejectsDuplicateNameOnRegister() {
        service.register("Nhoque", null, SMALL, LARGE, Set.of());

        assertThrows(DuplicateDishNameException.class,
                () -> service.register("NHOQUE", null, SMALL, LARGE, Set.of()));
        assertEquals(1, repository.count());
    }

    @Test
    @DisplayName("Rejects renaming a dish to the name of another dish")
    void rejectsDuplicateNameOnUpdate() {
        service.register("Nhoque", null, SMALL, LARGE, Set.of());
        Dish panqueca = service.register("Panqueca", null, SMALL, LARGE, Set.of());

        assertThrows(DuplicateDishNameException.class,
                () -> service.update(panqueca.getId(), "nhoque", null, SMALL, LARGE, Set.of(), List.of()));
        assertEquals("Panqueca", service.get(panqueca.getId()).getName());
    }

    @Test
    @DisplayName("Updates a dish, replacing its options and keeping its own name allowed")
    void updatesDish() {
        Dish nhoque = service.register("Nhoque", null, SMALL, LARGE, Set.of(DishOption.WITHOUT_BEANS));

        service.update(nhoque.getId(), "Nhoque", "Ao sugo", new BigDecimal("22.00"), new BigDecimal("28.00"),
                Set.of(DishOption.PROTEIN_ONLY), List.of());

        Dish stored = service.get(nhoque.getId());
        assertEquals("Ao sugo", stored.getDescription());
        assertEquals(new BigDecimal("22.00"), stored.getPriceSmall());
        assertEquals(new BigDecimal("28.00"), stored.getPriceLarge());
        assertEquals(Set.of(DishOption.PROTEIN_ONLY), stored.getOptions());
    }

    @Test
    @DisplayName("Removes every option when updated with none")
    void clearsOptions() {
        Dish nhoque = service.register("Nhoque", null, SMALL, LARGE, Set.of(DishOption.WITHOUT_BEANS));

        service.update(nhoque.getId(), "Nhoque", null, SMALL, LARGE, Set.of(), List.of());

        assertTrue(service.get(nhoque.getId()).getOptions().isEmpty());
    }

    @Test
    @DisplayName("Persists deactivation and reactivation")
    void deactivatesAndActivates() {
        UUID id = service.register("Nhoque", null, SMALL, LARGE, Set.of()).getId();

        service.deactivate(id);
        assertFalse(service.get(id).isActive());

        service.activate(id);
        assertTrue(service.get(id).isActive());
    }

    @Test
    @DisplayName("Throws DishNotFoundException for an unknown id")
    void throwsForUnknownDish() {
        UUID unknown = UUID.randomUUID();

        assertThrows(DishNotFoundException.class, () -> service.get(unknown));
        assertThrows(DishNotFoundException.class, () -> service.deactivate(unknown));
        assertThrows(DishNotFoundException.class,
                () -> service.update(unknown, "Nhoque", null, SMALL, LARGE, Set.of(), List.of()));
    }

    @Test
    @DisplayName("Lists dishes ordered by name with their options loaded")
    void listsOrderedByName() {
        service.register("Picadinho", null, SMALL, LARGE, Set.of(DishOption.WITHOUT_BEANS));
        service.register("Nhoque", null, SMALL, LARGE, Set.of());
        service.register("Panqueca", null, SMALL, LARGE, Set.of(DishOption.PROTEIN_ONLY));

        List<Dish> dishes = service.list();

        assertEquals(List.of("Nhoque", "Panqueca", "Picadinho"), dishes.stream().map(Dish::getName).toList());
        // Accessed outside the service transaction: fails if the options were not fetched.
        assertEquals(Set.of(DishOption.WITHOUT_BEANS), dishes.get(2).getOptions());
    }

    @Test
    @DisplayName("Database rejects a large price below the small price, backing the domain rule")
    void databaseEnforcesPriceOrder() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO dishes (id, name, price_small, price_large) VALUES (?, 'X', 30.00, 20.00)",
                UUID.randomUUID()));
    }

    @Test
    @DisplayName("Stores accompaniments, replaces them on update and suggests the names in use")
    void storesAccompaniments() {
        UUID id = service.register("Strogonoff", null, SMALL, LARGE, Set.of(DishOption.WITHOUT_BEANS, DishOption.PROTEIN_ONLY),
                List.of(new Accompaniment("Batata palha", null), new Accompaniment("Queijo", new BigDecimal("3")))).getId();
        service.register("Nhoque", null, SMALL, LARGE, Set.of(), List.of(new Accompaniment("Queijo", null)));

        assertEquals(2, service.get(id).getAccompaniments().size());
        assertEquals(List.of("Batata palha", "Queijo"), service.accompanimentNames());

        List<Accompaniment> changed = List.of(new Accompaniment("batata palha", null),
                new Accompaniment("Queijo", new BigDecimal("4.50")));
        service.update(id, "Strogonoff", null, SMALL, LARGE, Set.of(), changed);
        assertEquals(changed, service.get(id).getAccompaniments());

        service.update(id, "Strogonoff", null, SMALL, LARGE, Set.of(), List.of());
        assertTrue(service.list().getLast().getAccompaniments().isEmpty());
    }
}
