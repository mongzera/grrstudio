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
    private final boolean readOnly;
    private Path filePath;

    private String savedContent;

    public EditorTab(Path filePath) throws IOException {
        this(filePath, false);
    }

    public EditorTab(Path filePath, boolean readOnly) throws IOException {
        super(new BorderLayout());

        this.filePath = filePath;
        this.readOnly = readOnly;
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

        textArea.setEditable(!readOnly);

        if (readOnly) {
            // No drag-and-drop or drop import into a standard library file.
            textArea.setTransferHandler(null);
        }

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
        if (readOnly) return;

        String content = textArea.getText();

        Files.writeString(filePath, content);

        savedContent = content;
    }

    public boolean isDirty() {
        return !readOnly && !savedContent.equals(textArea.getText());
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    /**
     * Reloads the buffer from disk, keeping the caret roughly in place.
     *
     * @return true when the file content differed from the buffer
     */
    public boolean reloadFromDisk() throws IOException {
        String content = Files.readString(filePath);

        if (content.equals(textArea.getText())) {
            savedContent = content;
            return false;
        }

        int caret = textArea.getCaretPosition();

        textArea.setText(content);
        textArea.discardAllEdits();
        textArea.setCaretPosition(Math.min(caret, content.length()));
        savedContent = content;

        return true;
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