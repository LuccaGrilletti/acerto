package br.com.acerto.menu;

/**
 * A menu is assembled as a draft and becomes visible to customers once published.
 */
public enum MenuStatus {

    DRAFT("Rascunho"),
    PUBLISHED("Publicado");

    private final String label;

    MenuStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
