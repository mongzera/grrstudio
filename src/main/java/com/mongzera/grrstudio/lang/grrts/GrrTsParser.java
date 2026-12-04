package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsAst.*;
import com.mongzera.grrstudio.lang.grrts.GrrTsLexer.Token;
import com.mongzera.grrstudio.lang.grrts.GrrTsLexer.TokenType;

import java.util.ArrayList;
import java.util.List;

/**
 * Recursive-descent parser for GRR-TS with source-positioned diagnostics.
 */
public final class GrrTsParser {

    public record ParseError(
            String code,
            String title,
            String message,
            String cause,
            String fixHint,
            int line,
            int column,
            Integer endColumn,
            String severity
    ) {
    }

    private record TypeAnnotation(
            String typeName,
            Expr arraySizeExpr,
            List<Expr> arrayDimensions
    ) {
    }

    private final List<Token> tokens;
    private int pos;
    public final List<ParseError> errors = new ArrayList<>();

    public GrrTsParser(List<Token> tokens) {
        this.tokens = tokens.stream()
                .filter(t -> t.type() != TokenType.COMMENT)
                .toList();
    }

    public Program parseProgram() {
        List<ImportDecl> imports = new ArrayList<>();
        List<StructDecl> structs = new ArrayList<>();
        List<FunctionDecl> functions = new ArrayList<>();
        List<Stmt> statements = new ArrayList<>();

        while (!check(TokenType.EOF)) {
            int startPos = pos;

            if (match(TokenType.SEMICOLON)) {
                continue;
            }

            if (check(TokenType.IMPORT)) {
                imports.add(parseImportDecl());
            } else if (check(TokenType.EXPORT)) {
                Token exportTok = advance();

                if (check(TokenType.NATIVE)) {
                    Token nativeTok = advance();

                    if (check(TokenType.STRING_LITERAL)
                            || check(TokenType.CHAR_LITERAL)) {
                        Token symbol = advance();
                        match(TokenType.SEMICOLON);
                        statements.add(new NativeStmt(
                                symbol.value(),
                                nativeTok.line(),
                                nativeTok.column()
                        ));
                    } else {
                        functions.add(withExported(
                                parseFunctionDecl(true), true
                        ));
                    }
                } else if (check(TokenType.FUNCTION)) {
                    functions.add(withExported(
                            parseFunctionDecl(false), true
                    ));
                } else if (check(TokenType.STRUCT)) {
                    structs.add(withExported(parseStructDecl(), true));
                } else if (check(TokenType.LET)
                        || check(TokenType.CONST)) {
                    statements.add(withExported(
                            parseVarDecl(true), true
                    ));
                } else {
                    errors.add(new ParseError(
                            "GRR-SYN-102",
                            "Invalid 'export' declaration",
                            "Only 'function', 'native function', 'let', "
                                    + "'const', or 'struct' declarations can "
                                    + "be exported.",
                            "Found unexpected token '" + tokenText(peek())
                                    + "' after 'export'.",
                            "Use 'export let ...', 'export const ...', "
                                    + "'export function ...', 'export native "
                                    + "function ...', or 'export struct ...'.",
                            exportTok.line(),
                            exportTok.column(),
                            null,
                            "error"
                    ));
                    synchronize();
                }
            } else if (check(TokenType.NATIVE)) {
                Token nativeTok = advance();

                if (check(TokenType.STRING_LITERAL)
                        || check(TokenType.CHAR_LITERAL)) {
                    Token symbol = advance();
                    match(TokenType.SEMICOLON);
                    statements.add(new NativeStmt(
                            symbol.value(),
                            nativeTok.line(),
                            nativeTok.column()
                    ));
                } else {
                    functions.add(withExported(
                            parseFunctionDecl(true), false
                    ));
                }
            } else if (check(TokenType.STRUCT)) {
                structs.add(withExported(parseStructDecl(), false));
            } else if (check(TokenType.FUNCTION)) {
                functions.add(withExported(
                        parseFunctionDecl(false), false
                ));
            } else {
                statements.add(parseStatement());
            }

            if (pos == startPos && !check(TokenType.EOF)) {
                advance();
            }
        }

        return new Program(
                imports, structs, functions, statements, 1, 1
        );
    }

    private ImportDecl parseImportDecl() {
        Token keyword = expect(TokenType.IMPORT, "Expected 'import'");

        if (match(TokenType.STAR)) {
            expect(TokenType.AS, "Expected 'as' after '*'");
            Token alias = expect(
                    TokenType.IDENTIFIER,
                    "Expected namespace alias after 'as'"
            );
            expect(TokenType.FROM, "Expected 'from' in import");

            Token path = check(TokenType.STRING_LITERAL)
                    ? advance()
                    : expect(TokenType.IDENTIFIER, "Expected file path");

            match(TokenType.SEMICOLON);

            return new ImportDecl(
                    path.value(), alias.value(),
                    keyword.line(), keyword.column()
            );
        }

        String pathValue;

        if (check(TokenType.STRING_LITERAL)
                || check(TokenType.CHAR_LITERAL)) {
            pathValue = advance().value();
        } else {
            Token first = expect(
                    TokenType.IDENTIFIER,
                    "Expected module path string after import"
            );
            StringBuilder path = new StringBuilder(first.value());

            while (match(TokenType.SLASH) || match(TokenType.DOT)) {
                String separator = tokens.get(pos - 1).value();

                if (check(TokenType.IDENTIFIER)) {
                    path.append(separator).append(advance().value());
                }
            }

            pathValue = path.toString();
        }

        String alias = null;

        if (match(TokenType.AS)) {
            alias = expect(
                    TokenType.IDENTIFIER,
                    "Expected namespace identifier after 'as'"
            ).value();
        }

        match(TokenType.SEMICOLON);
        return new ImportDecl(
                pathValue, alias, keyword.line(), keyword.column()
        );
    }

    private StructDecl parseStructDecl() {
        Token keyword = expect(TokenType.STRUCT, "Expected 'struct'");
        Token name = expect(TokenType.IDENTIFIER, "Expected struct name");
        expect(TokenType.LBRACE, "Expected '{' after struct name");

        List<StructFieldDecl> fields = new ArrayList<>();
        int guard = 0;

        while (!check(TokenType.RBRACE) && !check(TokenType.EOF)) {
            int before = pos;
            Token field = expect(
                    TokenType.IDENTIFIER,
                    "Expected field name in struct"
            );
            expect(TokenType.COLON, "Expected ':' after struct field name");
            TypeAnnotation type = parseTypeAnnotation();

            if (!match(TokenType.SEMICOLON)) {
                match(TokenType.COMMA);
            }

            fields.add(new StructFieldDecl(
                    field.value(),
                    type.typeName(),
                    field.line(),
                    field.column()
            ));

            if (pos == before) {
                advance();
            }

            guard++;

            if (guard > 100_000) break;
        }

        expect(
                TokenType.RBRACE,
                "Expected '}' at end of struct declaration"
        );
        match(TokenType.SEMICOLON);

        return new StructDecl(
                name.value(), fields, null, false,
                keyword.line(), keyword.column()
        );
    }

    private FunctionDecl parseFunctionDecl(boolean isNative) {
        Token keyword = expect(TokenType.FUNCTION, "Expected 'function'");
        Token name = expect(TokenType.IDENTIFIER, "Expected function name");
        expect(TokenType.LPAREN, "Expected '(' after function name");

        List<FunctionParam> params = new ArrayList<>();

        if (!check(TokenType.RPAREN)) {
            do {
                Token paramName = expect(
                        TokenType.IDENTIFIER,
                        "Expected parameter name"
                );
                expect(
                        TokenType.COLON,
                        "Expected ':' after parameter name"
                );
                TypeAnnotation type = parseTypeAnnotation();

                params.add(new FunctionParam(
                        paramName.value(),
                        type.typeName(),
                        type.arrayDimensions(),
                        paramName.line(),
                        paramName.column()
                ));
            } while (match(TokenType.COMMA));
        }

        expect(
                TokenType.RPAREN,
                "Expected ')' after function parameters"
        );

        String returnType = "void";
        boolean hasExplicitReturnType = false;

        if (match(TokenType.COLON)) {
            returnType = parseTypeAnnotation().typeName();
            hasExplicitReturnType = true;
        }

        String nativeSymbol = null;
        BlockStmt body;

        if (match(TokenType.SEMICOLON)) {
            isNative = true;
            nativeSymbol = name.value();
            body = new BlockStmt(
                    List.of(), keyword.line(), keyword.column()
            );
        } else {
            if (check(TokenType.LBRACE)) {
                body = parseBlockStmt();
            } else {
                Stmt statement = parseStatement();
                body = new BlockStmt(
                        List.of(statement),
                        statement.line(),
                        statement.column()
                );
            }

            for (Stmt statement : body.statements()) {
                if (statement instanceof NativeStmt nativeStmt) {
                    isNative = true;
                    nativeSymbol = nativeStmt.symbol();
                    break;
                }
            }

            if (isNative && nativeSymbol == null) {
                nativeSymbol = name.value();
            }
        }

        match(TokenType.SEMICOLON);

        return new FunctionDecl(
                name.value(), params, returnType, body,
                null, false, isNative, nativeSymbol,
                hasExplicitReturnType,
                keyword.line(), keyword.column()
        );
    }

    private BlockStmt parseBlockStmt() {
        Token brace = expect(TokenType.LBRACE, "Expected '{'");
        List<Stmt> statements = new ArrayList<>();

        while (!check(TokenType.RBRACE) && !check(TokenType.EOF)) {
            int start = pos;
            statements.add(parseStatement());

            if (pos == start && !check(TokenType.EOF)) {
                advance();
            }
        }

        expect(TokenType.RBRACE, "Expected '}' to close block");
        return new BlockStmt(
                statements, brace.line(), brace.column()
        );
    }

    private Stmt parseStatement() {
        if (match(TokenType.EXPORT)) {
            if (check(TokenType.LET) || check(TokenType.CONST)) {
                return withExported(parseVarDecl(true), true);
            }
        }

        if (check(TokenType.LET) || check(TokenType.CONST)) {
            return parseVarDecl(true);
        }
        if (check(TokenType.IF)) return parseIfStmt();
        if (check(TokenType.WHILE)) return parseWhileStmt();
        if (check(TokenType.DO)) return parseDoWhileStmt();
        if (check(TokenType.FOR)) return parseForStmt();
        if (check(TokenType.RETURN)) return parseReturnStmt();
        if (check(TokenType.BREAK)) return parseBreakStmt();
        if (check(TokenType.CONTINUE)) return parseContinueStmt();
        if (check(TokenType.LBRACE)) return parseBlockStmt();

        if (check(TokenType.NATIVE)) {
            Token nativeTok = advance();
            Token symbol = expect(
                    TokenType.STRING_LITERAL,
                    "Expected native host symbol name string after 'native'"
            );
            match(TokenType.SEMICOLON);
            return new NativeStmt(
                    symbol.value(),
                    nativeTok.line(),
                    nativeTok.column()
            );
        }

        return parseAssignOrExprStmt(true);
    }

    private VarDecl parseVarDecl(boolean requireSemicolon) {
        Token keyword = advance();
        boolean isConst = keyword.type() == TokenType.CONST;
        Token name = expect(TokenType.IDENTIFIER, "Expected variable name");

        expect(
                TokenType.COLON,
                "Expected ':' and type annotation",
                "Variable '" + name.value() + "' was declared without a "
                        + "': <type>' annotation.",
                "Use 'let " + name.value() + " : int32 = 0;' or 'let "
                        + name.value() + " : int32;'."
        );

        TypeAnnotation type = parseTypeAnnotation();
        Expr initializer = null;

        if (match(TokenType.EQUALS)) {
            initializer = parseExpression();
        }

        if (requireSemicolon) {
            expect(
                    TokenType.SEMICOLON,
                    "Missing ';' after variable declaration"
            );
        }

        return new VarDecl(
                isConst, name.value(), type.typeName(),
                type.arraySizeExpr(), type.arrayDimensions(),
                initializer, null, false,
                keyword.line(), keyword.column()
        );
    }

    private IfStmt parseIfStmt() {
        Token keyword = expect(TokenType.IF, "Expected 'if'");
        expect(TokenType.LPAREN, "Expected '(' after 'if'");
        Expr condition = parseExpression();
        expect(TokenType.RPAREN, "Expected ')' after condition");

        BlockStmt thenBranch = check(TokenType.LBRACE)
                ? parseBlockStmt()
                : singleStatementBlock();

        Stmt elseBranch = null;

        if (match(TokenType.ELSE)) {
            if (check(TokenType.IF)) {
                elseBranch = parseIfStmt();
            } else if (check(TokenType.LBRACE)) {
                elseBranch = parseBlockStmt();
            } else {
                elseBranch = singleStatementBlock();
            }
        }

        return new IfStmt(
                condition, thenBranch, elseBranch,
                keyword.line(), keyword.column()
        );
    }

    private WhileStmt parseWhileStmt() {
        Token keyword = expect(TokenType.WHILE, "Expected 'while'");
        expect(TokenType.LPAREN, "Expected '(' after 'while'");
        Expr condition = parseExpression();
        expect(TokenType.RPAREN, "Expected ')' after condition");

        BlockStmt body = check(TokenType.LBRACE)
                ? parseBlockStmt()
                : singleStatementBlock();

        return new WhileStmt(
                condition, body, keyword.line(), keyword.column()
        );
    }

    private DoWhileStmt parseDoWhileStmt() {
        Token keyword = expect(TokenType.DO, "Expected 'do'");
        BlockStmt body = parseBlockStmt();
        expect(TokenType.WHILE, "Expected 'while' after 'do' block");
        expect(TokenType.LPAREN, "Expected '(' after 'while'");
        Expr condition = parseExpression();
        expect(TokenType.RPAREN, "Expected ')' after condition");
        match(TokenType.SEMICOLON);

        return new DoWhileStmt(
                body, condition, keyword.line(), keyword.column()
        );
    }

    private ForStmt parseForStmt() {
        Token keyword = expect(TokenType.FOR, "Expected 'for'");
        expect(TokenType.LPAREN, "Expected '(' after 'for'");

        Stmt init = null;
        if (!check(TokenType.SEMICOLON)) {
            init = check(TokenType.LET) || check(TokenType.CONST)
                    ? parseVarDecl(false)
                    : parseAssignOrExprStmt(false);
        }

        expect(
                TokenType.SEMICOLON,
                "Expected ';' after for-loop initializer"
        );

        Expr condition = null;
        if (!check(TokenType.SEMICOLON)) {
            condition = parseExpression();
        }

        expect(
                TokenType.SEMICOLON,
                "Expected ';' after for-loop condition"
        );

        Node update = null;
        if (!check(TokenType.RPAREN)) {
            Stmt statement = parseAssignOrExprStmt(false);
            update = statement instanceof AssignStmt
                    ? statement
                    : ((ExprStmt) statement).expression();
        }

        expect(
                TokenType.RPAREN,
                "Expected ')' after for-loop clauses"
        );

        BlockStmt body = check(TokenType.LBRACE)
                ? parseBlockStmt()
                : singleStatementBlock();

        return new ForStmt(
                init, condition, update, body,
                keyword.line(), keyword.column()
        );
    }

    private ReturnStmt parseReturnStmt() {
        Token keyword = expect(TokenType.RETURN, "Expected 'return'");
        Expr value = null;

        if (!check(TokenType.SEMICOLON) && !check(TokenType.RBRACE)) {
            value = parseExpression();
        }

        expect(TokenType.SEMICOLON, "Expected ';' after return statement");
        return new ReturnStmt(
                value, keyword.line(), keyword.column()
        );
    }

    private BreakStmt parseBreakStmt() {
        Token keyword = expect(TokenType.BREAK, "Expected 'break'");
        expect(TokenType.SEMICOLON, "Expected ';' after 'break'");
        return new BreakStmt(keyword.line(), keyword.column());
    }

    private ContinueStmt parseContinueStmt() {
        Token keyword = expect(TokenType.CONTINUE, "Expected 'continue'");
        expect(TokenType.SEMICOLON, "Expected ';' after 'continue'");
        return new ContinueStmt(keyword.line(), keyword.column());
    }

    private Stmt parseAssignOrExprStmt(boolean requireSemicolon) {
        Expr expr = parseExpression();

        String operator = switch (peek().type()) {
            case EQUALS -> "=";
            case PLUS_EQUALS -> "+=";
            case MINUS_EQUALS -> "-=";
            case STAR_EQUALS -> "*=";
            case SLASH_EQUALS -> "/=";
            case PERCENT_EQUALS -> "%=";
            default -> null;
        };

        if (operator != null) {
            Token opToken = advance();
            LValue target;

            if (expr instanceof LValue lvalue) {
                target = lvalue;
            } else {
                errors.add(new ParseError(
                        "GRR-SYN-102",
                        "Invalid Assignment Target",
                        "Cannot assign using '" + operator + "' to '"
                                + expr.getClass().getSimpleName() + "'.",
                        "Left-hand side must be a modifiable variable, "
                                + "struct field, or heap array slot.",
                        "Replace left-hand side with a variable name, struct "
                                + "field (p.x), or array slot (arr[i]).",
                        opToken.line(),
                        opToken.column(),
                        opToken.endColumn(),
                        "error"
                ));
                target = new Identifier(
                        "__invalid_assignment",
                        expr.line(),
                        expr.column()
                );
            }

            Expr value = parseExpression();

            if (requireSemicolon) {
                expect(
                        TokenType.SEMICOLON,
                        "Expected ';' after assignment"
                );
            }

            return new AssignStmt(
                    target, operator, value,
                    expr.line(), expr.column()
            );
        }

        if (requireSemicolon) {
            expect(
                    TokenType.SEMICOLON,
                    "Expected ';' after expression"
            );
        }

        return new ExprStmt(
                expr, expr.line(), expr.column()
        );
    }

    private Expr parseExpression() {
        return parseLogicalOr();
    }

    private Expr parseLogicalOr() {
        Expr left = parseLogicalAnd();

        while (match(TokenType.PIPE_PIPE)) {
            left = binary("||", left, parseLogicalAnd());
        }

        return left;
    }

    private Expr parseLogicalAnd() {
        Expr left = parseBitwiseOr();

        while (match(TokenType.AMP_AMP)) {
            left = binary("&&", left, parseBitwiseOr());
        }

        return left;
    }

    private Expr parseBitwiseOr() {
        Expr left = parseBitwiseXor();

        while (match(TokenType.PIPE)) {
            left = binary("|", left, parseBitwiseXor());
        }

        return left;
    }

    private Expr parseBitwiseXor() {
        Expr left = parseBitwiseAnd();

        while (match(TokenType.CARET)) {
            left = binary("^", left, parseBitwiseAnd());
        }

        return left;
    }

    private Expr parseBitwiseAnd() {
        Expr left = parseEquality();

        while (match(TokenType.AMP)) {
            left = binary("&", left, parseEquality());
        }

        return left;
    }

    private Expr parseEquality() {
        Expr left = parseRelational();

        while (check(TokenType.EQ_EQ) || check(TokenType.NOT_EQ)) {
            Token op = advance();
            left = binary(
                    op.type() == TokenType.EQ_EQ ? "==" : "!=",
                    left,
                    parseRelational()
            );
        }

        return left;
    }

    private Expr parseRelational() {
        Expr left = parseShift();

        while (check(TokenType.LT) || check(TokenType.LTE)
                || check(TokenType.GT) || check(TokenType.GTE)) {
            Token op = advance();
            String operator = switch (op.type()) {
                case LT -> "<";
                case LTE -> "<=";
                case GT -> ">";
                default -> ">=";
            };
            left = binary(operator, left, parseShift());
        }

        return left;
    }

    private Expr parseShift() {
        Expr left = parseAdditive();

        while (check(TokenType.LSHIFT) || check(TokenType.RSHIFT)) {
            Token op = advance();
            left = binary(
                    op.type() == TokenType.LSHIFT ? "<<" : ">>",
                    left,
                    parseAdditive()
            );
        }

        return left;
    }

    private Expr parseAdditive() {
        Expr left = parseMultiplicative();

        while (check(TokenType.PLUS) || check(TokenType.MINUS)) {
            Token op = advance();
            left = binary(
                    op.type() == TokenType.PLUS ? "+" : "-",
                    left,
                    parseMultiplicative()
            );
        }

        return left;
    }

    private Expr parseMultiplicative() {
        Expr left = parseCast();

        while (check(TokenType.STAR) || check(TokenType.SLASH)
                || check(TokenType.PERCENT)) {
            Token op = advance();
            String operator = switch (op.type()) {
                case STAR -> "*";
                case SLASH -> "/";
                default -> "%";
            };
            left = binary(operator, left, parseCast());
        }

        return left;
    }

    private Expr parseCast() {
        Expr expr = parseUnary();

        while (match(TokenType.AS)) {
            Token target = expect(
                    TokenType.IDENTIFIER,
                    "Expected type name after 'as'"
            );
            expr = new CastExpr(
                    expr, target.value(), expr.line(), expr.column()
            );
        }

        return expr;
    }

    private Expr parseUnary() {
        if (check(TokenType.PLUS_PLUS)
                || check(TokenType.MINUS_MINUS)) {
            Token op = advance();
            Expr target = parsePostfix();
            return new UpdateExpr(
                    op.type() == TokenType.PLUS_PLUS ? "++" : "--",
                    asLValue(target, op),
                    true,
                    op.line(),
                    op.column()
            );
        }

        if (check(TokenType.MINUS) || check(TokenType.PLUS)
                || check(TokenType.TILDE) || check(TokenType.BANG)) {
            Token op = advance();
            Expr operand = parseUnary();

            if (op.type() == TokenType.MINUS
                    && operand instanceof IntLiteral literal) {
                return new IntLiteral(
                        -literal.value(),
                        "-" + literal.raw(),
                        op.line(),
                        op.column()
                );
            }

            if (op.type() == TokenType.MINUS
                    && operand instanceof FloatLiteral literal) {
                return new FloatLiteral(
                        -literal.value(),
                        "-" + literal.raw(),
                        op.line(),
                        op.column()
                );
            }

            String operator = switch (op.type()) {
                case MINUS -> "-";
                case PLUS -> "+";
                case TILDE -> "~";
                default -> "!";
            };

            return new UnaryExpr(
                    operator, operand, op.line(), op.column()
            );
        }

        return parsePostfix();
    }

    private Expr parsePostfix() {
        Expr expr = parsePrimary();

        while (true) {
            if (match(TokenType.DOT)) {
                Token property = expect(
                        TokenType.IDENTIFIER,
                        "Expected field or member name after '.'"
                );

                if (expr instanceof Identifier identifier
                        && match(TokenType.LPAREN)) {
                    List<Expr> args = parseArguments();
                    expr = new CallExpr(
                            identifier.name() + "." + property.value(),
                            args,
                            expr.line(),
                            expr.column()
                    );
                } else {
                    expr = new MemberExpr(
                            expr, property.value(),
                            expr.line(), expr.column()
                    );
                }
            } else if (match(TokenType.LBRACKET)) {
                Expr index = parseExpression();
                expect(
                        TokenType.RBRACKET,
                        "Expected ']' after array index"
                );
                expr = new IndexExpr(
                        expr, index, expr.line(), expr.column()
                );
            } else if (check(TokenType.PLUS_PLUS)
                    || check(TokenType.MINUS_MINUS)) {
                Token op = advance();
                expr = new UpdateExpr(
                        op.type() == TokenType.PLUS_PLUS ? "++" : "--",
                        asLValue(expr, op),
                        false,
                        expr.line(),
                        expr.column()
                );
            } else {
                break;
            }
        }

        return expr;
    }

    private List<Expr> parseArguments() {
        List<Expr> args = new ArrayList<>();

        if (!check(TokenType.RPAREN)) {
            do {
                args.add(parseExpression());
            } while (match(TokenType.COMMA));
        }

        expect(TokenType.RPAREN, "Expected ')' after arguments");
        return args;
    }

    private Expr parsePrimary() {
        Token token = peek();

        if (match(TokenType.NEW)) {
            Token element = expect(
                    TokenType.IDENTIFIER,
                    "Expected element type after 'new'"
            );
            expect(
                    TokenType.LBRACKET,
                    "Expected '[' after type in 'new'"
            );
            Expr size = parseExpression();
            expect(
                    TokenType.RBRACKET,
                    "Expected ']' after array size"
            );
            return new NewArrayExpr(
                    element.value(), size, token.line(), token.column()
            );
        }

        if (match(TokenType.LBRACKET)) {
            List<Expr> elements = new ArrayList<>();

            while (!check(TokenType.RBRACKET)
                    && !check(TokenType.EOF)) {
                elements.add(parseExpression());

                if (!match(TokenType.COMMA)) break;
            }

            expect(
                    TokenType.RBRACKET,
                    "Expected ']' after array literal"
            );
            return new ArrayLiteral(
                    elements, token.line(), token.column()
            );
        }

        if (match(TokenType.INT_LITERAL)) {
            long value;

            try {
                value = Long.parseLong(token.value());
            } catch (NumberFormatException e) {
                value = 0;
            }

            return new IntLiteral(
                    value, token.value(), token.line(), token.column()
            );
        }

        if (match(TokenType.FLOAT_LITERAL)) {
            double value;

            try {
                value = Double.parseDouble(token.value());
            } catch (NumberFormatException e) {
                value = 0;
            }

            return new FloatLiteral(
                    value, token.value(), token.line(), token.column()
            );
        }

        if (match(TokenType.CHAR_LITERAL)) {
            return new CharLiteral(
                    token.value(),
                    token.value().isEmpty()
                            ? 0
                            : token.value().charAt(0),
                    token.line(),
                    token.column()
            );
        }

        if (match(TokenType.STRING_LITERAL)) {
            return new StringLiteral(
                    token.value(), token.line(), token.column()
            );
        }

        if (match(TokenType.TRUE)) {
            return new BoolLiteral(true, token.line(), token.column());
        }

        if (match(TokenType.FALSE)) {
            return new BoolLiteral(false, token.line(), token.column());
        }

        if (match(TokenType.LBRACE)) {
            List<StructFieldInit> fields = new ArrayList<>();

            if (!check(TokenType.RBRACE)) {
                do {
                    if (check(TokenType.RBRACE)) break;
                    Token name = expect(
                            TokenType.IDENTIFIER,
                            "Expected field name in struct literal"
                    );
                    expect(
                            TokenType.COLON,
                            "Expected ':' after field name"
                    );
                    Expr value = parseExpression();
                    fields.add(new StructFieldInit(
                            name.value(),
                            value,
                            name.line(),
                            name.column()
                    ));
                } while (match(TokenType.COMMA)
                        || match(TokenType.SEMICOLON));
            }

            expect(
                    TokenType.RBRACE,
                    "Expected '}' after struct literal"
            );
            return new StructLiteral(
                    fields, token.line(), token.column()
            );
        }

        if (match(TokenType.LPAREN)) {
            Expr expr = parseExpression();
            expect(TokenType.RPAREN, "Expected ')' after expression");
            return expr;
        }

        if (match(TokenType.IDENTIFIER)) {
            if (match(TokenType.LPAREN)) {
                return new CallExpr(
                        token.value(),
                        parseArguments(),
                        token.line(),
                        token.column()
                );
            }

            return new Identifier(
                    token.value(), token.line(), token.column()
            );
        }

        errors.add(new ParseError(
                "GRR-SYN-104",
                "Unexpected Token '" + tokenText(token) + "'",
                "Unexpected token '" + tokenText(token)
                        + "' while parsing expression.",
                "Expected a literal, identifier, struct literal, or "
                        + "function call, not '" + tokenText(token) + "'.",
                "Check for a missing operand before '" + tokenText(token)
                        + "' or remove the unexpected token.",
                token.line(),
                token.column(),
                token.endColumn(),
                "error"
        ));
        advance();
        return new IntLiteral(0, "0", token.line(), token.column());
    }

    private TypeAnnotation parseTypeAnnotation() {
        Token base = expect(
                TokenType.IDENTIFIER,
                "Expected type annotation",
                "Every variable, parameter, and struct field in GRR-TS "
                        + "requires an explicit type.",
                "Provide a primitive type (int32, uint8, float, char, etc.) "
                        + "or struct name."
        );

        String typeName = base.value();

        if (match(TokenType.DOT)) {
            Token sub = expect(
                    TokenType.IDENTIFIER,
                    "Expected struct name after '.'"
            );
            typeName += "." + sub.value();
        }

        List<Expr> dimensions = new ArrayList<>();

        while (match(TokenType.LBRACKET)) {
            if (!check(TokenType.RBRACKET)) {
                dimensions.add(parseExpression());
            }
            expect(
                    TokenType.RBRACKET,
                    "Expected ']' in array type annotation"
            );
            typeName += "[]";
        }

        Expr size = dimensions.isEmpty() ? null : dimensions.get(0);
        return new TypeAnnotation(typeName, size, dimensions);
    }

    private BlockStmt singleStatementBlock() {
        Stmt statement = parseStatement();
        return new BlockStmt(
                List.of(statement), statement.line(), statement.column()
        );
    }

    private Expr binary(String operator, Expr left, Expr right) {
        return new BinaryExpr(
                operator, left, right, left.line(), left.column()
        );
    }

    private LValue asLValue(Expr expr, Token token) {
        if (expr instanceof LValue lvalue) {
            return lvalue;
        }

        errors.add(new ParseError(
                "GRR-SYN-102",
                "Invalid Update Target",
                "Cannot apply '" + token.value() + "' to '"
                        + expr.getClass().getSimpleName() + "'.",
                "Increment and decrement require a modifiable variable, "
                        + "struct field, or heap array slot.",
                "Use '++' or '--' on a variable, field, or array element.",
                token.line(),
                token.column(),
                token.endColumn(),
                "error"
        ));

        return new Identifier(
                "__invalid_update", expr.line(), expr.column()
        );
    }

    private FunctionDecl withExported(FunctionDecl fn, boolean exported) {
        return new FunctionDecl(
                fn.name(), fn.params(), fn.returnType(), fn.body(),
                fn.sourceFile(), exported, fn.isNative(), fn.nativeSymbol(),
                fn.hasExplicitReturnType(), fn.line(), fn.column()
        );
    }

    private StructDecl withExported(StructDecl decl, boolean exported) {
        return new StructDecl(
                decl.name(), decl.fields(), decl.sourceFile(), exported,
                decl.line(), decl.column()
        );
    }

    private VarDecl withExported(VarDecl decl, boolean exported) {
        return new VarDecl(
                decl.isConst(), decl.name(), decl.typeName(),
                decl.arraySizeExpr(), decl.arrayDimensions(),
                decl.initializer(), decl.sourceFile(), exported,
                decl.line(), decl.column()
        );
    }

    private void synchronize() {
        advance();

        while (!check(TokenType.EOF)) {
            if (pos > 0 && tokens.get(pos - 1).type()
                    == TokenType.SEMICOLON) {
                return;
            }

            switch (peek().type()) {
                case IMPORT, STRUCT, FUNCTION, LET, CONST, FOR, IF, WHILE,
                     DO, RETURN -> {
                    return;
                }
                default -> advance();
            }
        }
    }

    private Token expect(TokenType type, String message) {
        return expect(type, message, null, null);
    }

    private Token expect(
            TokenType type,
            String message,
            String cause,
            String fixHint
    ) {
        if (check(type)) {
            return advance();
        }

        Token token = peek();
        Token previous = tokens.get(Math.max(0, pos - 1));
        String found = token.type() == TokenType.EOF
                ? "end of file"
                : "'" + tokenText(token) + "'";

        errors.add(new ParseError(
                "GRR-SYN-101",
                message,
                message + ", but found " + found + ".",
                cause != null
                        ? cause
                        : "After '" + tokenText(previous) + "' on line "
                        + previous.line() + ", the parser expected " + type
                        + " to complete the statement.",
                fixHint != null
                        ? fixHint
                        : (type == TokenType.SEMICOLON
                        ? "Add a semicolon ';' at the end of line "
                        + previous.line() + "."
                        : "Insert the expected token before " + found + "."),
                type == TokenType.SEMICOLON
                        ? previous.line()
                        : token.line(),
                type == TokenType.SEMICOLON
                        ? previous.endColumn()
                        : token.column(),
                token.endColumn(),
                "error"
        ));

        return token;
    }

    private boolean check(TokenType type) {
        return peek().type() == type;
    }

    private boolean match(TokenType... types) {
        for (TokenType type : types) {
            if (check(type)) {
                advance();
                return true;
            }
        }

        return false;
    }

    private Token advance() {
        Token token = peek();

        if (token.type() != TokenType.EOF) {
            pos++;
        }

        return token;
    }

    private Token peek() {
        if (pos >= tokens.size()) {
            return tokens.get(tokens.size() - 1);
        }

        return tokens.get(pos);
    }

    private static String tokenText(Token token) {
        if (token.type() == TokenType.EOF) {
            return "end of file";
        }

        return token.value().isEmpty()
                ? token.type().name()
                : token.value();
    }
}
