package com.mealloop.app;

public class AskMessage {
    public final boolean mine;
    public final String text;

    public AskMessage(boolean mine, String text) {
        this.mine = mine;
        this.text = text;
    }
}
