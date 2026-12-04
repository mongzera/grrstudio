package com.mongzera.grrstudio.gui.editor;

import org.fife.ui.rsyntaxtextarea.AbstractTokenMaker;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.TokenMap;
import org.fife.ui.rsyntaxtextarea.TokenTypes;

import javax.swing.text.Segment;
import java.util.Set;

/**
 * Syntax highlighting for GRR-TS ({@code .grrts}) files. This is a separate
 * tokenizer from {@link GrrTokenMaker}, so GRR assembly highlighting is
 * unaffected.
 */
public class GrrTsTokenMaker extends AbstractTokenMaker {

    public static final String SYNTAX_STYLE = "text/grrts";

    private static final Set<String> KEYWORDS = Set.of(
            "let", "const", "export", "native", "function", "fn", "struct",
            "interface", "import", "as", "from", "new", "return", "if",
            "else", "while", "do", "for", "break", "continue"
    );

    private static final Set<String> PRIMITIVE_TYPES = Set.of(
            "uint8", "uint16", "uint32", "uint64",
            "int8", "int16", "int32", "int64",
            "float", "double", "char", "boolean", "void"
    );

    @Override
    public TokenMap getWordsToHighlight() {
        return null;
    }

    @Override
    public Token getTokenList(
            Segment text,
            int initialTokenType,
            int startOffset
    ) {
        resetTokenList();

        char[] array = text.array;
        int offset = text.offset;
        int end = offset + text.count;
        int i = offset;

        if (initialTokenType == TokenTypes.COMMENT_MULTILINE) {
            int close = indexOf(array, offset, end, "*/");

            if (close < 0) {
                addToken(text, offset, end - 1,
                        TokenTypes.COMMENT_MULTILINE,
                        startOffset + offset - offset);
                addNullToken();
                return firstToken;
            }

            i = close + 2;
            addToken(text, offset, i - 1,
                    TokenTypes.COMMENT_MULTILINE,
                    startOffset + offset - offset);
        }

        while (i < end) {
            char current = array[i];

            if (Character.isWhitespace(current)) {
                int start = i;

                while (i < end && Character.isWhitespace(array[i])) {
                    i++;
                }

                addToken(text, start, i - 1, TokenTypes.WHITESPACE,
                        startOffset + start - offset);
                continue;
            }

            if (current == '/' && i + 1 < end && array[i + 1] == '/') {
                addToken(text, i, end - 1, TokenTypes.COMMENT_EOL,
                        startOffset + i - offset);
                break;
            }

            if (current == '/' && i + 1 < end && array[i + 1] == '*') {
                int start = i;
                int close = indexOf(array, i + 2, end, "*/");

                if (close < 0) {
                    addToken(text, start, end - 1,
                            TokenTypes.COMMENT_MULTILINE,
                            startOffset + start - offset);
                    addNullToken();
                    return firstToken;
                }

                i = close + 2;
                addToken(text, start, i - 1,
                        TokenTypes.COMMENT_MULTILINE,
                        startOffset + start - offset);
                continue;
            }

            if (current == '"' || current == '\'') {
                int start = i;
                char quote = current;
                i++;

                while (i < end) {
                    char ch = array[i];

                    if (ch == '\\' && i + 1 < end) {
                        i += 2;
                        continue;
                    }

                    i++;

                    if (ch == quote) {
                        break;
                    }
                }

                addToken(
                        text,
                        start,
                        i - 1,
                        quote == '"'
                                ? TokenTypes.LITERAL_STRING_DOUBLE_QUOTE
                                : TokenTypes.LITERAL_CHAR,
                        startOffset + start - offset
                );
                continue;
            }

            if (Character.isDigit(current)) {
                int start = i;
                int type = TokenTypes.LITERAL_NUMBER_DECIMAL_INT;

                if (current == '0' && i + 1 < end
                        && (array[i + 1] == 'x' || array[i + 1] == 'X')) {
                    i += 2;

                    while (i < end && isHexDigit(array[i])) {
                        i++;
                    }

                    type = TokenTypes.LITERAL_NUMBER_HEXADECIMAL;
                } else if (current == '0' && i + 1 < end
                        && (array[i + 1] == 'b' || array[i + 1] == 'B')) {
                    i += 2;

                    while (i < end
                            && (array[i] == '0' || array[i] == '1')) {
                        i++;
                    }
                } else {
                    while (i < end && Character.isDigit(array[i])) {
                        i++;
                    }

                    if (i + 1 < end && array[i] == '.'
                            && Character.isDigit(array[i + 1])) {
                        type = TokenTypes.LITERAL_NUMBER_FLOAT;
                        i++;

                        while (i < end && Character.isDigit(array[i])) {
                            i++;
                        }
                    }

                    if (i < end && (array[i] == 'f' || array[i] == 'F')) {
                        type = TokenTypes.LITERAL_NUMBER_FLOAT;
                        i++;
                    }
                }

                addToken(text, start, i - 1, type,
                        startOffset + start - offset);
                continue;
            }

            if (isIdentifierStart(current)) {
                int start = i++;

                while (i < end && isIdentifierPart(array[i])) {
                    i++;
                }

                String word = new String(array, start, i - start);
                int type;

                if (KEYWORDS.contains(word)) {
                    type = TokenTypes.RESERVED_WORD;
                } else if (word.equals("true") || word.equals("false")) {
                    type = TokenTypes.LITERAL_BOOLEAN;
                } else if (PRIMITIVE_TYPES.contains(word)) {
                    type = TokenTypes.DATA_TYPE;
                } else if (nextNonWhitespaceIsOpenParen(array, i, end)) {
                    type = TokenTypes.FUNCTION;
                } else {
                    type = TokenTypes.IDENTIFIER;
                }

                addToken(text, start, i - 1, type,
                        startOffset + start - offset);
                continue;
            }

            int start = i;
            i++;

            if (i < end && isTwoCharOperator(current, array[i])) {
                i++;
            }

            String operator = new String(array, start, i - start);
            int type = ";,:(){}[]".contains(operator)
                    ? TokenTypes.SEPARATOR
                    : TokenTypes.OPERATOR;

            addToken(text, start, i - 1, type,
                    startOffset + start - offset);
        }

        addNullToken();
        return firstToken;
    }

    private static boolean nextNonWhitespaceIsOpenParen(
            char[] array,
            int index,
            int end
    ) {
        int i = index;

        while (i < end && Character.isWhitespace(array[i])) {
            i++;
        }

        return i < end && array[i] == '(';
    }

    private static int indexOf(
            char[] array,
            int start,
            int end,
            String needle
    ) {
        for (int i = start; i + needle.length() <= end; i++) {
            boolean match = true;

            for (int j = 0; j < needle.length(); j++) {
                if (array[i + j] != needle.charAt(j)) {
                    match = false;
                    break;
                }
            }

            if (match) return i;
        }

        return -1;
    }

    private static boolean isTwoCharOperator(char first, char second) {
        if (second == '=' && "=!<>&|+-*/%".indexOf(first) >= 0) {
            return true;
        }

        return (first == '&' && second == '&')
                || (first == '|' && second == '|')
                || (first == '<' && second == '<')
                || (first == '>' && second == '>')
                || (first == '+' && second == '+')
                || (first == '-' && second == '-');
    }

    private static boolean isIdentifierStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private static boolean isIdentifierPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean isHexDigit(char c) {
        return Character.isDigit(c)
                || (c >= 'a' && c <= 'f')
                || (c >= 'A' && c <= 'F');
    }
}
