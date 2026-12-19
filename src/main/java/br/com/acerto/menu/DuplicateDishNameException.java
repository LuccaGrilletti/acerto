package br.com.acerto.menu;

public class DuplicateDishNameException extends RuntimeException {
    public DuplicateDishNameException(String name) {
        super("A dish with the given name already exists: " + name);
    }
}
