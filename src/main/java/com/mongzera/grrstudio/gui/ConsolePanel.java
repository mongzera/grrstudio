package com.mongzera.grrstudio.gui;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.*;

/**
 * Read-only console that collects build, upload and UART output. Common ANSI
 * SGR escape sequences (colors, bold, italic, reset) are rendered instead of
 * being shown as raw text.
 */
public class ConsolePanel extends JPanel {

    private static final int MAX_CHARS = 200_000;

    private static final Color[] ANSI_COLORS = {
            new Color(0x5C6370), // black
            new Color(0xE06C75), // red
            new Color(0x98C379), // green
            new Color(0xE5C07B), // yellow
            new Color(0x61AFEF), // blue
            new Color(0xC678DD), // magenta
            new Color(0x56B6C2), // cyan
            new Color(0xDCDFE4)  // white
    };

    private static final Color[] ANSI_BRIGHT_COLORS = {
            new Color(0x7F848E), // bright black
            new Color(0xFF7A85), // bright red
            new Color(0xB5E890), // bright green
            new Color(0xFFD68A), // bright yellow
            new Color(0x7FC4FF), // bright blue
            new Color(0xE29EF0), // bright magenta
            new Color(0x7FE3EE), // bright cyan
            new Color(0xFFFFFF)  // bright white
    };

    private final JTextPane text = new JTextPane();

    private final StringBuilder escape = new StringBuilder();
    private boolean inEscape;

    private SimpleAttributeSet attributes = new SimpleAttributeSet();
    private Color foreground;
    private boolean bold;
    private boolean italic;

    public ConsolePanel() {
        super(new BorderLayout());

        text.setEditable(false);
        text.setFont(new Font("Monospaced", Font.PLAIN, 12));

        JScrollPane scroll = new JScrollPane(text);
        scroll.setBorder(null);

        JLabel title = new JLabel("CONSOLE");
        title.setBorder(
                BorderFactory.createEmptyBorder(4, 8, 4, 8)
        );

        add(title, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
    }

    public void append(String chunk) {
        if (chunk == null || chunk.isEmpty()) return;

        if (SwingUtilities.isEventDispatchThread()) {
            appendNow(chunk);
        } else {
            SwingUtilities.invokeLater(() -> appendNow(chunk));
        }
    }

    public void appendLine(String line) {
        append(line + System.lineSeparator());
    }

    private void appendNow(String chunk) {
        StyledDocument document = text.getStyledDocument();
        StringBuilder run = new StringBuilder();

        try {
            for (int i = 0; i < chunk.length(); i++) {
                char c = chunk.charAt(i);

                if (inEscape) {
                    escape.append(c);

                    if (c == 'm') {
                        flushRun(document, run);
                        applyAnsi(escape.toString());
                        escape.setLength(0);
                        inEscape = false;
                    } else if (Character.isLetter(c)) {
                        // Non-SGR sequence (cursor movement, clear, ...): drop it.
                        escape.setLength(0);
                        inEscape = false;
                    } else if (escape.length() > 32) {
                        escape.setLength(0);
                        inEscape = false;
                    }

                    continue;
                }

                if (c == '\u001B') {
                    flushRun(document, run);
                    inEscape = true;
                    escape.setLength(0);
                    continue;
                }

                if (c == '\r') {
                    continue;
                }

                run.append(c);
            }

            flushRun(document, run);

        } catch (BadLocationException ignored) {
            // Document changed concurrently; output is best-effort.
        }

        int overflow = document.getLength() - MAX_CHARS;

        if (overflow > 0) {
            try {
                document.remove(0, overflow);
            } catch (BadLocationException ignored) {
                // Trimming is best-effort.
            }
        }

        text.setCaretPosition(document.getLength());
    }

    private void flushRun(StyledDocument document, StringBuilder run)
            throws BadLocationException {
        if (run.length() == 0) return;

        document.insertString(
                document.getLength(),
                run.toString(),
                attributes
        );

        run.setLength(0);
    }

    private void applyAnsi(String sequence) {
        if (!sequence.startsWith("[") || !sequence.endsWith("m")) {
            return;
        }

        String body = sequence.substring(1, sequence.length() - 1);

        if (body.isEmpty()) {
            resetState();
            rebuildAttributes();
            return;
        }

        for (String token : body.split(";")) {
            if (token.isEmpty()) {
                resetState();
                continue;
            }

            int code;

            try {
                code = Integer.parseInt(token);
            } catch (NumberFormatException e) {
                continue;
            }

            if (code == 0) {
                resetState();
            } else if (code == 1) {
                bold = true;
            } else if (code == 3) {
                italic = true;
            } else if (code == 22) {
                bold = false;
            } else if (code == 23) {
                italic = false;
            } else if (code >= 30 && code <= 37) {
                foreground = ANSI_COLORS[code - 30];
            } else if (code == 39) {
                foreground = null;
            } else if (code >= 90 && code <= 97) {
                foreground = ANSI_BRIGHT_COLORS[code - 90];
            }
        }

        rebuildAttributes();
    }

    private void resetState() {
        foreground = null;
        bold = false;
        italic = false;
    }

    private void rebuildAttributes() {
        attributes = new SimpleAttributeSet();

        if (foreground != null) {
            StyleConstants.setForeground(attributes, foreground);
        }

        StyleConstants.setBold(attributes, bold);
        StyleConstants.setItalic(attributes, italic);
    }
}
