package com.mongzera.grrstudio.gui.editor;

import org.fife.ui.rsyntaxtextarea.TokenMaker;
import org.fife.ui.rsyntaxtextarea.TokenMakerFactory;

import java.util.HashSet;
import java.util.Set;

/**
 * Registers {@link GrrTokenMaker} and delegates every built-in syntax style to
 * the previously installed factory.
 */
public final class GrrTokenMakerFactory extends TokenMakerFactory {

    private final TokenMakerFactory delegate;

    public GrrTokenMakerFactory(TokenMakerFactory delegate) {
        this.delegate = delegate;
    }

    @Override
    protected TokenMaker getTokenMakerImpl(String key) {
        if (GrrTokenMaker.SYNTAX_STYLE.equals(key)) {
            return new GrrTokenMaker();
        }

        if (GrrTsTokenMaker.SYNTAX_STYLE.equals(key)) {
            return new GrrTsTokenMaker();
        }

        return delegate.getTokenMaker(key);
    }

    @Override
    public Set<String> keySet() {
        Set<String> keys = new HashSet<>(delegate.keySet());
        keys.add(GrrTokenMaker.SYNTAX_STYLE);
        keys.add(GrrTsTokenMaker.SYNTAX_STYLE);
        return keys;
    }
}
