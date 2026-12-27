package br.com.acerto.menu;

/** Meals of one offering in active orders. Both zero when every order of it was cancelled. */
public record OrderedMeals(long small, long large) {

    public static final OrderedMeals NONE = new OrderedMeals(0, 0);
}
