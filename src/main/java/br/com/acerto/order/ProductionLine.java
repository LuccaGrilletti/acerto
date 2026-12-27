package br.com.acerto.order;

import br.com.acerto.menu.DishOption;
import br.com.acerto.menu.MealSize;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What the kitchen makes on a day: meals of one dish, size and set of options, and who ordered
 * them. Meals with different options are different lines, because they are packed differently.
 */
public record ProductionLine(String dishName, MealSize size, List<DishOption> options, List<Buyer> buyers) {

    /** One client's meals in the line, summed over their orders of the day. */
    public record Buyer(String name, long quantity) {
    }

    private record Key(String dishName, MealSize size, Set<DishOption> options) {
    }

    public long quantity() {
        return buyers.stream().mapToLong(Buyer::quantity).sum();
    }

    /**
     * Sums the orders, which must not include cancelled ones. Lines of the same dish and size stay
     * together, the one without options first.
     */
    static List<ProductionLine> of(Collection<Order> orders, Map<UUID, String> clientNames) {
        Map<Key, Map<UUID, Long>> meals = new HashMap<>();
        for (Order order : orders) {
            for (OrderItem item : order.getItems()) {
                meals.computeIfAbsent(new Key(item.getDishName(), item.getSize(), Set.copyOf(item.getOptions())),
                        key -> new HashMap<>()).merge(order.getClientId(), (long) item.getQuantity(), Long::sum);
            }
        }
        return meals.entrySet().stream()
                .map(line -> new ProductionLine(line.getKey().dishName(), line.getKey().size(),
                        line.getKey().options().stream().sorted().toList(), buyers(line.getValue(), clientNames)))
                .sorted(Comparator.comparing(ProductionLine::dishName).thenComparing(ProductionLine::size)
                        .thenComparing(line -> line.options().stream().map(option -> String.valueOf(option.ordinal()))
                                .collect(Collectors.joining())))
                .toList();
    }

    private static List<Buyer> buyers(Map<UUID, Long> quantities, Map<UUID, String> clientNames) {
        return quantities.entrySet().stream()
                .map(buyer -> new Buyer(clientNames.getOrDefault(buyer.getKey(), "Cliente"), buyer.getValue()))
                .sorted(Comparator.comparing(Buyer::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }
}
