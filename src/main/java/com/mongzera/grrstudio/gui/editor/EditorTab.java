package com.mongzera.grrstudio.gui.editor;

import org.fife.ui.rsyntaxtextarea.*;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.io.IOException;
import java.io.InputStream;

public class EditorTab extends JPanel {

    static {
        TokenMakerFactory defaults = TokenMakerFactory.getDefaultInstance();

        if (!(defaults instanceof GrrTokenMakerFactory)) {
            TokenMakerFactory.setDefaultInstance(
                    new GrrTokenMakerFactory(defaults)
            );
        }
    }

    private final RSyntaxTextArea textArea;
    private Path filePath;

    private String savedContent;

    public EditorTab(Path filePath) throws IOException {
        super(new BorderLayout());

        this.filePath = filePath;
        this.savedContent = Files.readString(filePath);

        textArea = new RSyntaxTextArea();

        configureEditor();

        textArea.setText(savedContent);
        textArea.discardAllEdits();
        textArea.setCaretPosition(0);

        RTextScrollPane scrollPane =
                new RTextScrollPane(textArea);

        scrollPane.setLineNumbersEnabled(true);

        add(scrollPane, BorderLayout.CENTER);
    }

    private void configureEditor() {
        textArea.setSyntaxEditingStyle(
                getSyntaxStyle()
        );

        textArea.setCodeFoldingEnabled(true);
        textArea.setAntiAliasingEnabled(true);
        textArea.setAutoIndentEnabled(true);
        textArea.setBracketMatchingEnabled(true);
        textArea.setMarkOccurrences(true);

        textArea.setTabSize(4);
        textArea.setTabsEmulated(true);

        applyTheme();

        textArea.setFont(
                new Font("Monospaced", Font.PLAIN, 14)
        );
    }

    private String getSyntaxStyle() {
        String name = filePath.getFileName().toString();

        if (name.endsWith(".ts"))
            return SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT;

        if (name.endsWith(".grrts"))
            return GrrTsTokenMaker.SYNTAX_STYLE;

        if (name.endsWith(".grr"))
            return GrrTokenMaker.SYNTAX_STYLE;

        if (name.endsWith(".json"))
            return SyntaxConstants.SYNTAX_STYLE_JSON;

        if (name.endsWith(".c") || name.endsWith(".h"))
            return SyntaxConstants.SYNTAX_STYLE_C;

        return SyntaxConstants.SYNTAX_STYLE_NONE;
    }

    private void applyTheme() {
        try (InputStream input = getClass()
                .getResourceAsStream(
                        "/org/fife/ui/rsyntaxtextarea/themes/dark.xml"
                )) {

            if (input != null) {
                Theme.load(input).apply(textArea);
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void save() throws IOException {
        String content = textArea.getText();

        Files.writeString(filePath, content);

        savedContent = content;
    }

    public boolean isDirty() {
        return !savedContent.equals(textArea.getText());
    }

    public void updatePath(Path newPath) {
        filePath = newPath;
        textArea.setSyntaxEditingStyle(getSyntaxStyle());
    }

    public Path getFilePath() {
        return filePath;
    }

    public String getFileName() {
        return filePath.getFileName().toString();
    }

    public RSyntaxTextArea getTextArea() {
        return textArea;
    }

    public String getContent() {
        return textArea.getText();
    }
}