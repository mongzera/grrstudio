package com.mongzera.grrstudio.gui.editor;

import org.fife.ui.rsyntaxtextarea.AbstractTokenMaker;
import org.fife.ui.rsyntaxtextarea.Token;
import org.fife.ui.rsyntaxtextarea.TokenMap;
import org.fife.ui.rsyntaxtextarea.TokenTypes;

import javax.swing.text.Segment;
import java.util.Locale;
import java.util.Set;

/**
 * Syntax highlighting for GRR assembly ({@code .grr}) files.
 *
 * <p>Recognizes segment directives ({@code ::_global}, {@code :=_data}),
 * labels ({@code .loop:}), uppercase instructions, data types, numbers,
 * strings, and {@code ;} comments.</p>
 */
public class GrrTokenMaker extends AbstractTokenMaker {

    public static final String SYNTAX_STYLE = "text/grr";

    private static final Set<String> DATA_TYPES = Set.of(
            "uint8", "uint16", "uint32", "uint64",
            "int8", "int16", "int32", "int64",
            "float", "double", "char"
    );

    private static final Set<String> DIRECTIVE_NAMES = Set.of(
            "_global", "_data", "_const"
    );

    @Override
    public TokenMap getWordsToHighlight() {
        return null;
    }

    @Override
    public Token getTokenList(Segment text, int initialTokenType, int startOffset) {
        resetTokenList();

        char[] array = text.array;
        int offset = text.offset;
        int end = offset + text.count;

        boolean expectCallee = false;
        boolean expectDirectiveName = false;

        int i = offset;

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

            if (current == ';') {
                addToken(text, i, end - 1, TokenTypes.COMMENT_EOL,
                        startOffset + i - offset);
                break;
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

                int type = quote == '"'
                        ? TokenTypes.LITERAL_STRING_DOUBLE_QUOTE
                        : TokenTypes.LITERAL_CHAR;

                addToken(text, start, i - 1, type,
                        startOffset + start - offset);

                expectCallee = false;
                expectDirectiveName = false;
                continue;
            }

            if (current == '.'
                    && i + 1 < end
                    && isIdentifierStart(array[i + 1])) {

                int start = i++;

                while (i < end && isIdentifierPart(array[i])) {
                    i++;
                }

                if (i < end && array[i] == ':') {
                    i++;
                }

                addToken(text, start, i - 1, TokenTypes.VARIABLE,
                        startOffset + start - offset);

                expectCallee = false;
                expectDirectiveName = false;
                continue;
            }

            if (current == ':'
                    && i + 1 < end
                    && (array[i + 1] == ':' || array[i + 1] == '=')) {

                int start = i;
                i += 2;

                int nameStart = i;

                while (i < end && isIdentifierPart(array[i])) {
                    i++;
                }

                addToken(text, start, i - 1, TokenTypes.PREPROCESSOR,
                        startOffset + start - offset);

                expectCallee = false;
                expectDirectiveName = i == nameStart;
                continue;
            }

            if (Character.isDigit(current)
                    || (current == '-'
                        && i + 1 < end
                        && Character.isDigit(array[i + 1]))) {

                int start = i;
                int type = TokenTypes.LITERAL_NUMBER_DECIMAL_INT;

                if (current == '-') {
                    i++;
                }

                if (i + 1 < end && array[i] == '0'
                        && (array[i + 1] == 'x' || array[i + 1] == 'X')) {

                    i += 2;

                    while (i < end && isHexDigit(array[i])) {
                        i++;
                    }

                    type = TokenTypes.LITERAL_NUMBER_HEXADECIMAL;

                } else if (i + 1 < end && array[i] == '0'
                        && (array[i + 1] == 'b' || array[i + 1] == 'B')) {

                    i += 2;

                    while (i < end && (array[i] == '0' || array[i] == '1')) {
                        i++;
                    }

                } else {
                    while (i < end && Character.isDigit(array[i])) {
                        i++;
                    }
                }

                addToken(text, start, i - 1, type,
                        startOffset + start - offset);

                expectCallee = false;
                expectDirectiveName = false;
                continue;
            }

            if (isIdentifierStart(current)) {
                int start = i++;

                while (i < end && isIdentifierPart(array[i])) {
                    i++;
                }

                String word = new String(array, start, i - start);
                int type;

                if (expectDirectiveName || DIRECTIVE_NAMES.contains(word)) {
                    type = TokenTypes.PREPROCESSOR;
                } else if (isDataType(word)) {
                    type = TokenTypes.DATA_TYPE;
                } else if (isMnemonic(word)) {
                    type = TokenTypes.RESERVED_WORD;
                } else if (expectCallee) {
                    type = TokenTypes.FUNCTION;
                } else {
                    type = TokenTypes.IDENTIFIER;
                }

                if (type == TokenTypes.RESERVED_WORD) {
                    expectCallee = word.equals("INVOKE_NATIVE")
                            || word.equals("CALL");
                } else {
                    expectCallee = false;
                }

                expectDirectiveName = false;

                addToken(text, start, i - 1, type,
                        startOffset + start - offset);
                continue;
            }

            int start = i++;

            addToken(text, start, i - 1, TokenTypes.OPERATOR,
                    startOffset + start - offset);

            expectCallee = false;
            expectDirectiveName = false;
        }

        addNullToken();

        return firstToken;
    }

    private static boolean isDataType(String word) {
        return DATA_TYPES.contains(word.toLowerCase(Locale.ROOT));
    }

    /**
     * Instructions are uppercase (PUSH, H_ALLOC, INVOKE_NATIVE); everything
     * else uses identifiers in their original case.
     */
    private static boolean isMnemonic(String word) {
        boolean hasLetter = false;

        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);

            if (Character.isLetter(c)) {
                hasLetter = true;

                if (!Character.isUpperCase(c)) {
                    return false;
                }
            } else if (!Character.isDigit(c) && c != '_') {
                return false;
            }
        }

        return hasLetter;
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
