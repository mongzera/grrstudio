package com.mongzera.grrstudio.lang.grrts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lexer for GRR-TS, the TypeScript-like language targeting GRRVM.
 */
public final class GrrTsLexer {

    public enum TokenType {
        LET, CONST, STRUCT, FUNCTION, RETURN, IF, ELSE, WHILE, FOR, DO, BREAK,
        CONTINUE, TRUE, FALSE, AS, NEW, IMPORT, FROM, EXPORT, NATIVE,
        IDENTIFIER, INT_LITERAL, FLOAT_LITERAL, CHAR_LITERAL, STRING_LITERAL,
        COLON, SEMICOLON, COMMA, DOT, LPAREN, RPAREN, LBRACE, RBRACE,
        LBRACKET, RBRACKET, EQUALS, PLUS_EQUALS, MINUS_EQUALS, STAR_EQUALS,
        SLASH_EQUALS, PERCENT_EQUALS, PLUS, MINUS, STAR, SLASH, PERCENT,
        PLUS_PLUS, MINUS_MINUS, EQ_EQ, NOT_EQ, LT, LTE, GT, GTE, AMP, PIPE,
        CARET, TILDE, LSHIFT, RSHIFT, AMP_AMP, PIPE_PIPE, BANG, COMMENT, EOF
    }

    public record Token(
            TokenType type,
            String value,
            int line,
            int column,
            int endColumn
    ) {
    }

    public record LexError(
            String code,
            String title,
            String message,
            String cause,
            String fixHint,
            int line,
            int column,
            Integer endColumn
    ) {
    }

    public record LexResult(List<Token> tokens, List<LexError> errors) {
    }

    private static final Map<String, TokenType> KEYWORDS = new HashMap<>();

    static {
        KEYWORDS.put("let", TokenType.LET);
        KEYWORDS.put("const", TokenType.CONST);
        KEYWORDS.put("struct", TokenType.STRUCT);
        KEYWORDS.put("interface", TokenType.STRUCT);
        KEYWORDS.put("function", TokenType.FUNCTION);
        KEYWORDS.put("fn", TokenType.FUNCTION);
        KEYWORDS.put("return", TokenType.RETURN);
        KEYWORDS.put("if", TokenType.IF);
        KEYWORDS.put("else", TokenType.ELSE);
        KEYWORDS.put("while", TokenType.WHILE);
        KEYWORDS.put("for", TokenType.FOR);
        KEYWORDS.put("do", TokenType.DO);
        KEYWORDS.put("break", TokenType.BREAK);
        KEYWORDS.put("continue", TokenType.CONTINUE);
        KEYWORDS.put("true", TokenType.TRUE);
        KEYWORDS.put("false", TokenType.FALSE);
        KEYWORDS.put("as", TokenType.AS);
        KEYWORDS.put("new", TokenType.NEW);
        KEYWORDS.put("import", TokenType.IMPORT);
        KEYWORDS.put("from", TokenType.FROM);
        KEYWORDS.put("export", TokenType.EXPORT);
        KEYWORDS.put("native", TokenType.NATIVE);
    }

    private GrrTsLexer() {
    }

    public static LexResult tokenize(String source, boolean includeComments) {
        List<Token> tokens = new ArrayList<>();
        List<LexError> errors = new ArrayList<>();

        int i = 0;
        int line = 1;
        int col = 1;
        int length = source.length();

        while (i < length) {
            char ch = source.charAt(i);

            if (ch == ' ' || ch == '\t' || ch == '\r') {
                i++;
                col++;
                continue;
            }

            if (ch == '\n') {
                i++;
                line++;
                col = 1;
                continue;
            }

            if (ch == '/' && i + 1 < length && source.charAt(i + 1) == '/') {
                int startCol = col;
                i += 2;
                col += 2;
                StringBuilder text = new StringBuilder();

                while (i < length && source.charAt(i) != '\n') {
                    text.append(source.charAt(i));
                    i++;
                    col++;
                }

                if (includeComments) {
                    tokens.add(new Token(
                            TokenType.COMMENT,
                            text.toString().trim(),
                            line,
                            startCol,
                            col
                    ));
                }
                continue;
            }

            if (ch == '/' && i + 1 < length && source.charAt(i + 1) == '*') {
                int startLine = line;
                int startCol = col;
                i += 2;
                col += 2;
                StringBuilder text = new StringBuilder();

                while (i < length && !(source.charAt(i) == '*'
                        && i + 1 < length && source.charAt(i + 1) == '/')) {
                    if (source.charAt(i) == '\n') {
                        line++;
                        col = 1;
                    } else {
                        col++;
                    }
                    text.append(source.charAt(i));
                    i++;
                }

                if (i < length) {
                    i += 2;
                    col += 2;
                } else {
                    errors.add(new LexError(
                            "GRR-LEX-001",
                            "Unterminated Multi-Line Comment",
                            "Multi-line comment starting with \"/*\" was "
                                    + "never closed.",
                            "The lexer reached the end of the file after "
                                    + "opening a block comment at line "
                                    + startLine + ", column " + startCol + ".",
                            "Add a closing \"*/\" at the end of your comment "
                                    + "block.",
                            startLine,
                            startCol,
                            null
                    ));
                }

                if (includeComments) {
                    tokens.add(new Token(
                            TokenType.COMMENT,
                            text.toString().trim(),
                            startLine,
                            startCol,
                            col
                    ));
                }
                continue;
            }

            if (ch == '"') {
                int startCol = col;
                i++;
                col++;
                StringBuilder value = new StringBuilder();

                while (i < length && source.charAt(i) != '"'
                        && source.charAt(i) != '\n') {
                    if (source.charAt(i) == '\\' && i + 1 < length) {
                        i++;
                        col++;
                    }
                    value.append(source.charAt(i));
                    i++;
                    col++;
                }

                if (i < length && source.charAt(i) == '"') {
                    i++;
                    col++;
                    tokens.add(new Token(
                            TokenType.STRING_LITERAL,
                            value.toString(),
                            line,
                            startCol,
                            col
                    ));
                } else {
                    errors.add(new LexError(
                            "GRR-LEX-002",
                            "Unterminated String Literal",
                            "String literal is missing its closing double "
                                    + "quote (\").",
                            "A double quote was opened on this line, but a "
                                    + "newline or EOF was encountered before "
                                    + "the closing quote.",
                            "Close the string literal with a matching double "
                                    + "quote on the same line.",
                            line,
                            startCol,
                            col
                    ));
                }
                continue;
            }

            if (ch == '\'') {
                int startCol = col;
                i++;
                col++;
                StringBuilder content = new StringBuilder();

                while (i < length && source.charAt(i) != '\''
                        && source.charAt(i) != '\n') {
                    if (source.charAt(i) == '\\' && i + 1 < length) {
                        i++;
                        col++;
                        char esc = source.charAt(i);

                        switch (esc) {
                            case 'n' -> content.append('\n');
                            case 't' -> content.append('\t');
                            case 'r' -> content.append('\r');
                            case '0' -> content.append('\0');
                            default -> content.append(esc);
                        }
                    } else {
                        content.append(source.charAt(i));
                    }
                    i++;
                    col++;
                }

                if (i < length && source.charAt(i) == '\'') {
                    i++;
                    col++;

                    if (content.length() == 1) {
                        tokens.add(new Token(
                                TokenType.CHAR_LITERAL,
                                content.toString(),
                                line,
                                startCol,
                                col
                        ));
                    } else if (content.length() > 1) {
                        tokens.add(new Token(
                                TokenType.STRING_LITERAL,
                                content.toString(),
                                line,
                                startCol,
                                col
                        ));
                    } else {
                        errors.add(new LexError(
                                "GRR-LEX-003",
                                "Empty Character Literal",
                                "Character literal '' cannot be empty.",
                                "GRRVM 'char' requires a single 8-bit ASCII "
                                        + "character value.",
                                "Provide a single character inside single "
                                        + "quotes, e.g. 'A' or '\\0'.",
                                line,
                                startCol,
                                col
                        ));
                    }
                } else {
                    errors.add(new LexError(
                            "GRR-LEX-004",
                            "Unterminated Character Literal",
                            "Literal starting with single quote was not "
                                    + "closed.",
                            "A single quote was opened without a matching "
                                    + "closing single quote on the same line.",
                            "Add a closing single quote, e.g. 'A'.",
                            line,
                            startCol,
                            col
                    ));
                }
                continue;
            }

            if (Character.isDigit(ch)) {
                int startCol = col;

                if (ch == '0' && i + 1 < length
                        && (source.charAt(i + 1) == 'x'
                        || source.charAt(i + 1) == 'X')) {
                    int start = i;
                    i += 2;
                    col += 2;

                    while (i < length && isHexDigit(source.charAt(i))) {
                        i++;
                        col++;
                    }

                    String raw = source.substring(start, i);
                    long parsed;

                    try {
                        parsed = Long.parseLong(raw.substring(2), 16);
                    } catch (NumberFormatException e) {
                        parsed = 0;
                    }

                    tokens.add(new Token(
                            TokenType.INT_LITERAL,
                            Long.toString(parsed),
                            line,
                            startCol,
                            col
                    ));
                    continue;
                }

                if (ch == '0' && i + 1 < length
                        && (source.charAt(i + 1) == 'b'
                        || source.charAt(i + 1) == 'B')) {
                    i += 2;
                    col += 2;
                    int start = i;

                    while (i < length
                            && (source.charAt(i) == '0'
                            || source.charAt(i) == '1')) {
                        i++;
                        col++;
                    }

                    String raw = source.substring(start, i);
                    long parsed;

                    try {
                        parsed = raw.isEmpty() ? 0 : Long.parseLong(raw, 2);
                    } catch (NumberFormatException e) {
                        parsed = 0;
                    }

                    tokens.add(new Token(
                            TokenType.INT_LITERAL,
                            Long.toString(parsed),
                            line,
                            startCol,
                            col
                    ));
                    continue;
                }

                StringBuilder number = new StringBuilder();
                boolean isFloat = false;

                while (i < length && Character.isDigit(source.charAt(i))) {
                    number.append(source.charAt(i));
                    i++;
                    col++;
                }

                if (i + 1 < length && source.charAt(i) == '.'
                        && Character.isDigit(source.charAt(i + 1))) {
                    isFloat = true;
                    number.append('.');
                    i++;
                    col++;

                    while (i < length
                            && Character.isDigit(source.charAt(i))) {
                        number.append(source.charAt(i));
                        i++;
                        col++;
                    }
                }

                if (i < length && (source.charAt(i) == 'f'
                        || source.charAt(i) == 'F')) {
                    isFloat = true;
                    i++;
                    col++;
                }

                tokens.add(new Token(
                        isFloat ? TokenType.FLOAT_LITERAL
                                : TokenType.INT_LITERAL,
                        number.toString(),
                        line,
                        startCol,
                        col
                ));
                continue;
            }

            if (isAlpha(ch)) {
                int startCol = col;
                StringBuilder identifier = new StringBuilder();

                while (i < length && isAlnum(source.charAt(i))) {
                    identifier.append(source.charAt(i));
                    i++;
                    col++;
                }

                String word = identifier.toString();
                TokenType type = KEYWORDS.getOrDefault(
                        word, TokenType.IDENTIFIER
                );

                tokens.add(new Token(
                        type, word, line, startCol, col
                ));
                continue;
            }

            int startCol = col;
            char next = i + 1 < length ? source.charAt(i + 1) : '\0';
            char next2 = i + 2 < length ? source.charAt(i + 2) : '\0';

            if (ch == '=' && next == '=' && next2 == '=') {
                tokens.add(new Token(
                        TokenType.EQ_EQ, "===", line, startCol, startCol + 3
                ));
                i += 3;
                col += 3;
                continue;
            }

            if (ch == '!' && next == '=' && next2 == '=') {
                tokens.add(new Token(
                        TokenType.NOT_EQ, "!==", line, startCol, startCol + 3
                ));
                i += 3;
                col += 3;
                continue;
            }

            String two = "" + ch + next;
            TokenType twoType = switch (two) {
                case "==" -> TokenType.EQ_EQ;
                case "!=" -> TokenType.NOT_EQ;
                case "<=" -> TokenType.LTE;
                case ">=" -> TokenType.GTE;
                case "<<" -> TokenType.LSHIFT;
                case ">>" -> TokenType.RSHIFT;
                case "&&" -> TokenType.AMP_AMP;
                case "||" -> TokenType.PIPE_PIPE;
                case "++" -> TokenType.PLUS_PLUS;
                case "--" -> TokenType.MINUS_MINUS;
                case "+=" -> TokenType.PLUS_EQUALS;
                case "-=" -> TokenType.MINUS_EQUALS;
                case "*=" -> TokenType.STAR_EQUALS;
                case "/=" -> TokenType.SLASH_EQUALS;
                case "%=" -> TokenType.PERCENT_EQUALS;
                default -> null;
            };

            if (twoType != null) {
                tokens.add(new Token(
                        twoType, two, line, startCol, startCol + 2
                ));
                i += 2;
                col += 2;
                continue;
            }

            TokenType oneType = switch (ch) {
                case ':' -> TokenType.COLON;
                case ';' -> TokenType.SEMICOLON;
                case ',' -> TokenType.COMMA;
                case '.' -> TokenType.DOT;
                case '(' -> TokenType.LPAREN;
                case ')' -> TokenType.RPAREN;
                case '{' -> TokenType.LBRACE;
                case '}' -> TokenType.RBRACE;
                case '[' -> TokenType.LBRACKET;
                case ']' -> TokenType.RBRACKET;
                case '=' -> TokenType.EQUALS;
                case '+' -> TokenType.PLUS;
                case '-' -> TokenType.MINUS;
                case '*' -> TokenType.STAR;
                case '/' -> TokenType.SLASH;
                case '%' -> TokenType.PERCENT;
                case '<' -> TokenType.LT;
                case '>' -> TokenType.GT;
                case '&' -> TokenType.AMP;
                case '|' -> TokenType.PIPE;
                case '^' -> TokenType.CARET;
                case '~' -> TokenType.TILDE;
                case '!' -> TokenType.BANG;
                default -> null;
            };

            if (oneType != null) {
                tokens.add(new Token(
                        oneType, String.valueOf(ch), line, startCol,
                        startCol + 1
                ));
                i++;
                col++;
                continue;
            }

            errors.add(new LexError(
                    "GRR-LEX-005",
                    "Unexpected Character '" + ch + "'",
                    "Unrecognized character '" + ch + "' in source stream.",
                    "The character '" + ch + "' is not a valid GRR-TS "
                            + "operator, delimiter, or identifier symbol.",
                    "Remove '" + ch + "' or replace it with a valid operator "
                            + "or identifier.",
                    line,
                    col,
                    startCol + 1
            ));
            i++;
            col++;
        }

        tokens.add(new Token(TokenType.EOF, "", line, col, col));
        return new LexResult(tokens, errors);
    }

    private static boolean isAlpha(char ch) {
        return (ch >= 'a' && ch <= 'z')
                || (ch >= 'A' && ch <= 'Z')
                || ch == '_';
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    private static boolean isHexDigit(char ch) {
        return isDigit(ch)
                || (ch >= 'a' && ch <= 'f')
                || (ch >= 'A' && ch <= 'F');
    }

    private static boolean isAlnum(char ch) {
        return isAlpha(ch) || isDigit(ch);
    }
}
