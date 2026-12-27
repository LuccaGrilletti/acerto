package br.com.acerto.order;

import br.com.acerto.menu.MealSize;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the kitchen makes on a day: meals of one dish, size and choices (options and
 * accompaniments), and who ordered them. Meals with different choices are different lines, because they are packed differently.
 */
public record ProductionLine(String dishName, MealSize size, List<String> details, List<Buyer> buyers) {

    /** One client's meals in the line, summed over their orders of the day. */
    public record Buyer(String name, long quantity) {
    }

    private record Key(String dishName, MealSize size, List<String> details) {
    }

    public long quantity() {
        return buyers.stream().mapToLong(Buyer::quantity).sum();
    }

    /**
     * Sums the orders, which must not include cancelled ones. Lines of the same dish and size stay
     * together, the plain one first.
     */
    static List<ProductionLine> of(Collection<Order> orders, Map<UUID, String> clientNames) {
        Map<Key, Map<UUID, Long>> meals = new HashMap<>();
        for (Order order : orders) {
            for (OrderItem item : order.getItems()) {
                meals.computeIfAbsent(new Key(item.getDishName(), item.getSize(), item.getDetails()),
                        key -> new HashMap<>()).merge(order.getClientId(), (long) item.getQuantity(), Long::sum);
            }
        }
        return meals.entrySet().stream()
                .map(line -> new ProductionLine(line.getKey().dishName(), line.getKey().size(),
                        line.getKey().details(), buyers(line.getValue(), clientNames)))
                .sorted(Comparator.comparing(ProductionLine::dishName).thenComparing(ProductionLine::size)
                        .thenComparing(line -> String.join(", ", line.details())))
                .toList();
    }

    private static List<Buyer> buyers(Map<UUID, Long> quantities, Map<UUID, String> clientNames) {
        return quantities.entrySet().stream()
                .map(buyer -> new Buyer(clientNames.getOrDefault(buyer.getKey(), "Cliente"), buyer.getValue()))
                .sorted(Comparator.comparing(Buyer::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }
}
