package com.mongzera.grrstudio.lang.grrts;

import java.util.List;

/**
 * Abstract syntax tree for GRR-TS, a TypeScript-like language that compiles to
 * GRR assembly. Nodes are immutable records with one-based source positions.
 */
public final class GrrTsAst {

    private GrrTsAst() {
    }

    public interface Node {
        int line();

        int column();
    }

    public sealed interface Expr extends Node permits LValue, BinaryExpr,
            UnaryExpr, UpdateExpr, CallExpr, ArrayLiteral, NewArrayExpr,
            StructLiteral, CastExpr, IntLiteral, FloatLiteral, CharLiteral,
            BoolLiteral, StringLiteral {
    }

    /**
     * Expressions that can appear on the left-hand side of an assignment.
     */
    public sealed interface LValue extends Expr
            permits Identifier, MemberExpr, IndexExpr {
    }

    public sealed interface Stmt extends Node permits VarDecl, AssignStmt,
            IfStmt, WhileStmt, DoWhileStmt, ForStmt, ReturnStmt, BreakStmt,
            ContinueStmt, BlockStmt, ExprStmt, NativeStmt {
    }

    public record Program(
            List<ImportDecl> imports,
            List<StructDecl> structs,
            List<FunctionDecl> functions,
            List<Stmt> statements,
            int line,
            int column
    ) implements Node {
    }

    public record ImportDecl(
            String path,
            String alias,
            int line,
            int column
    ) implements Node {
    }

    public record StructFieldDecl(
            String name,
            String typeName,
            int line,
            int column
    ) implements Node {
    }

    public record StructDecl(
            String name,
            List<StructFieldDecl> fields,
            String sourceFile,
            boolean isExported,
            int line,
            int column
    ) implements Node {
    }

    public record FunctionParam(
            String name,
            String typeName,
            List<Expr> arrayDimensions,
            int line,
            int column
    ) implements Node {
    }

    public record FunctionDecl(
            String name,
            List<FunctionParam> params,
            String returnType,
            BlockStmt body,
            String sourceFile,
            boolean isExported,
            boolean isNative,
            String nativeSymbol,
            boolean hasExplicitReturnType,
            int line,
            int column
    ) implements Node {
    }

    public record VarDecl(
            boolean isConst,
            String name,
            String typeName,
            Expr arraySizeExpr,
            List<Expr> arrayDimensions,
            Expr initializer,
            String sourceFile,
            boolean isExported,
            int line,
            int column
    ) implements Stmt {
    }

    public record AssignStmt(
            LValue target,
            String operator,
            Expr value,
            int line,
            int column
    ) implements Stmt {
    }

    public record IfStmt(
            Expr condition,
            BlockStmt thenBranch,
            Stmt elseBranch,
            int line,
            int column
    ) implements Stmt {
    }

    public record WhileStmt(
            Expr condition,
            BlockStmt body,
            int line,
            int column
    ) implements Stmt {
    }

    public record DoWhileStmt(
            BlockStmt body,
            Expr condition,
            int line,
            int column
    ) implements Stmt {
    }

    /**
     * {@code update} is either an {@link AssignStmt} or an {@link Expr}.
     */
    public record ForStmt(
            Stmt init,
            Expr condition,
            Node update,
            BlockStmt body,
            int line,
            int column
    ) implements Stmt {
    }

    public record ReturnStmt(
            Expr value,
            int line,
            int column
    ) implements Stmt {
    }

    public record BreakStmt(int line, int column) implements Stmt {
    }

    public record ContinueStmt(int line, int column) implements Stmt {
    }

    public record BlockStmt(
            List<Stmt> statements,
            int line,
            int column
    ) implements Stmt {
    }

    public record ExprStmt(
            Expr expression,
            int line,
            int column
    ) implements Stmt {
    }

    public record NativeStmt(
            String symbol,
            int line,
            int column
    ) implements Stmt {
    }

    public record BinaryExpr(
            String operator,
            Expr left,
            Expr right,
            int line,
            int column
    ) implements Expr {
    }

    public record UnaryExpr(
            String operator,
            Expr operand,
            int line,
            int column
    ) implements Expr {
    }

    public record UpdateExpr(
            String operator,
            LValue target,
            boolean prefix,
            int line,
            int column
    ) implements Expr {
    }

    public record CallExpr(
            String callee,
            List<Expr> args,
            int line,
            int column
    ) implements Expr {
    }

    public record MemberExpr(
            Expr object,
            String property,
            int line,
            int column
    ) implements LValue {
    }

    public record IndexExpr(
            Expr object,
            Expr index,
            int line,
            int column
    ) implements LValue {
    }

    public record ArrayLiteral(
            List<Expr> elements,
            int line,
            int column
    ) implements Expr {
    }

    public record NewArrayExpr(
            String elementType,
            Expr size,
            int line,
            int column
    ) implements Expr {
    }

    public record StructFieldInit(
            String name,
            Expr value,
            int line,
            int column
    ) implements Node {
    }

    public record StructLiteral(
            List<StructFieldInit> fields,
            int line,
            int column
    ) implements Expr {
    }

    public record CastExpr(
            Expr expression,
            String targetType,
            int line,
            int column
    ) implements Expr {
    }

    public record Identifier(
            String name,
            int line,
            int column
    ) implements LValue {
    }

    public record IntLiteral(
            long value,
            String raw,
            int line,
            int column
    ) implements Expr {
    }

    public record FloatLiteral(
            double value,
            String raw,
            int line,
            int column
    ) implements Expr {
    }

    public record CharLiteral(
            String character,
            int ascii,
            int line,
            int column
    ) implements Expr {
    }

    public record BoolLiteral(
            boolean value,
            int line,
            int column
    ) implements Expr {
    }

    public record StringLiteral(
            String value,
            int line,
            int column
    ) implements Expr {
    }
}
