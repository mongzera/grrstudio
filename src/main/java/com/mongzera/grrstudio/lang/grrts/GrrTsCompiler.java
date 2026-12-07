package com.mongzera.grrstudio.lang.grrts;

import com.mongzera.grrstudio.lang.grrts.GrrTsAst.*;
import com.mongzera.grrstudio.lang.grrts.GrrTsLexer.LexError;
import com.mongzera.grrstudio.lang.grrts.GrrTsLexer.Token;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.DiagnosticSuggestion;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.EmittedAsmLine;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.FunctionSignature;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GlobalDataDeclaration;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsCompilationResult;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsDiagnostic;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.GrrTsOptions;
import com.mongzera.grrstudio.lang.grrts.GrrTsModel.TopLevelSymbol;
import com.mongzera.grrstudio.lang.grrts.GrrTsParser.ParseError;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GRR-TS compiler entry point. Lexes and parses the module graph, then runs
 * struct/function registration, memory layout, and code generation.
 */
public class GrrTsCompiler extends GrrTsStatementCodeGen {

    public GrrTsCompiler() {
        this(GrrTsOptions.defaults());
    }

    public GrrTsCompiler(GrrTsOptions options) {
        super(options);
    }

    public GrrTsCompilationResult compile(String source) {
        return compile(
                source,
                Map.of(),
                "src/main.grrts",
                Map.of()
        );
    }

    public GrrTsCompilationResult compile(
            String source,
            Map<String, String> projectFiles,
            String entryFilePath
    ) {
        return compile(source, projectFiles, entryFilePath, Map.of());
    }

    public GrrTsCompilationResult compile(
            String source,
            Map<String, String> projectFiles,
            String entryFilePath,
            Map<String, String> stdlibFiles
    ) {
        diagnostics = new ArrayList<>();
        structs.clear();
        functions.clear();
        topLevelSymbols.clear();
        globalDataDeclarations = new ArrayList<>();
        localAllocations = new ArrayList<>();
        heapAllocations = new ArrayList<>();
        subroutineLines = new LinkedHashMap<>();
        currentFile = entryFilePath;
        entryFile = entryFilePath;

        filesMap = new LinkedHashMap<>();
        filesMap.putAll(GrrTsImportResolver.DEFAULT_STDLIB_MODULES);

        if (stdlibFiles != null) {
            filesMap.putAll(stdlibFiles);
        }

        if (projectFiles != null) {
            filesMap.putAll(projectFiles);
        }

        filesMap.put(entryFilePath, source);

        Program ast = parseAndLinkModules(entryFilePath, filesMap);

        if (diagnostics.stream().anyMatch(
                diagnostic -> diagnostic.severity().equals("error"))) {
            return buildResult(ast);
        }

        resolveStructs(ast.structs());
        registerFunctions(ast.functions());
        compileGlobal(ast.statements());

        for (FunctionDecl function : ast.functions()) {
            compileFunction(function);
        }

        return buildResult(ast);
    }

    private Program parseSingleFile(String filePath, String content) {
        GrrTsLexer.LexResult lexResult = GrrTsLexer.tokenize(
                content, false
        );

        for (LexError lexError : lexResult.errors()) {
            diagnose(
                    lexError.code(),
                    lexError.title(),
                    lexError.message(),
                    lexError.cause(),
                    lexError.fixHint(),
                    lexError.line(),
                    lexError.column(),
                    lexError.endColumn(),
                    filePath,
                    "in file " + filePath,
                    "error",
                    "lexer",
                    null
            );
        }

        GrrTsParser parser = new GrrTsParser(lexResult.tokens());
        Program ast = parser.parseProgram();

        for (ParseError error : parser.errors) {
            diagnose(
                    error.code(),
                    error.title(),
                    error.message(),
                    error.cause(),
                    error.fixHint(),
                    error.line(),
                    error.column(),
                    error.endColumn(),
                    filePath,
                    "in file " + filePath,
                    error.severity(),
                    "parser",
                    null
            );
        }

        return ast;
    }

    private Program parseAndLinkModules(
            String entryPath,
            Map<String, String> files
    ) {
        Program entryAst = parseSingleFile(
                entryPath, files.getOrDefault(entryPath, "")
        );

        List<StructDecl> combinedStructs = new ArrayList<>();
        List<FunctionDecl> combinedFunctions = new ArrayList<>();
        List<Stmt> combinedStatements = new ArrayList<>();

        Map<String, String> structOrigins = new LinkedHashMap<>();
        Map<String, String> functionOrigins = new LinkedHashMap<>();
        Map<String, String> variableOrigins = new LinkedHashMap<>();

        for (StructDecl struct : entryAst.structs()) {
            structOrigins.put(struct.name(), entryPath);
        }

        for (FunctionDecl function : entryAst.functions()) {
            functionOrigins.put(function.name(), entryPath);
        }

        for (Stmt statement : entryAst.statements()) {
            if (statement instanceof VarDecl declaration) {
                variableOrigins.put(declaration.name(), entryPath);
            }
        }

        Set<String> visitedModuleKeys = new HashSet<>();
        Set<String> activeStack = new HashSet<>();
        activeStack.add(entryPath);

        processImports(
                entryAst,
                entryPath,
                files,
                combinedStructs,
                combinedFunctions,
                combinedStatements,
                structOrigins,
                functionOrigins,
                variableOrigins,
                visitedModuleKeys,
                activeStack
        );

        for (StructDecl struct : entryAst.structs()) {
            combinedStructs.add(new StructDecl(
                    struct.name(),
                    struct.fields(),
                    entryPath,
                    struct.isExported(),
                    struct.line(),
                    struct.column()
            ));
        }

        for (FunctionDecl function : entryAst.functions()) {
            combinedFunctions.add(new FunctionDecl(
                    function.name(),
                    function.params(),
                    function.returnType(),
                    function.body(),
                    entryPath,
                    function.isExported(),
                    function.isNative(),
                    function.nativeSymbol(),
                    function.hasExplicitReturnType(),
                    function.line(),
                    function.column()
            ));
        }

        for (Stmt statement : entryAst.statements()) {
            if (statement instanceof VarDecl declaration) {
                combinedStatements.add(new VarDecl(
                        declaration.isConst(),
                        declaration.name(),
                        declaration.typeName(),
                        declaration.arraySizeExpr(),
                        declaration.arrayDimensions(),
                        declaration.initializer(),
                        entryPath,
                        declaration.isExported(),
                        declaration.line(),
                        declaration.column()
                ));
            } else {
                combinedStatements.add(statement);
            }
        }

        return new Program(
                entryAst.imports(),
                combinedStructs,
                combinedFunctions,
                combinedStatements,
                1,
                1
        );
    }

    private void processImports(
            Program currentAst,
            String currentFilePath,
            Map<String, String> files,
            List<StructDecl> combinedStructs,
            List<FunctionDecl> combinedFunctions,
            List<Stmt> combinedStatements,
            Map<String, String> structOrigins,
            Map<String, String> functionOrigins,
            Map<String, String> variableOrigins,
            Set<String> visitedModuleKeys,
            Set<String> activeStack
    ) {
        for (ImportDecl importDecl : currentAst.imports()) {
            String resolvedPath = GrrTsImportResolver
                    .resolveImportFilePath(
                            importDecl.path(), currentFilePath, files, Map.of()
                    );

            if (resolvedPath == null) {
                String available = String.join(
                        ", ", files.keySet().stream().limit(5).toList()
                );
                diagnose(
                        "GRR-MOD-201",
                        "Unresolved Module Import",
                        "Cannot find module '" + importDecl.path()
                                + "' imported from '" + currentFilePath
                                + "'.",
                        "No file matching '" + importDecl.path()
                                + "' exists in the project workspace.",
                        "Verify the path in the Explorer or create '"
                                + importDecl.path() + "'. Available files: "
                                + available + ".",
                        importDecl.line(),
                        importDecl.column(),
                        importDecl.column() + 1,
                        currentFilePath,
                        "module import in " + currentFilePath,
                        "error",
                        "module",
                        null
                );
                continue;
            }

            if (activeStack.contains(resolvedPath)) {
                diagnose(
                        "GRR-MOD-203",
                        "Circular Import Dependency",
                        "Circular import detected between '"
                                + currentFilePath + "' and '" + resolvedPath
                                + "'.",
                        "'" + resolvedPath + "' is already being imported "
                                + "higher up in the import chain ("
                                + String.join(" -> ", activeStack) + ").",
                        "Extract shared structs or functions into a "
                                + "dedicated third file and import that.",
                        importDecl.line(),
                        importDecl.column(),
                        importDecl.column() + 1,
                        currentFilePath,
                        "module import in " + currentFilePath,
                        "error",
                        "module",
                        null
                );
                continue;
            }

            String moduleKey = resolvedPath + "::"
                    + (importDecl.alias() == null ? "*" : importDecl.alias());

            if (!visitedModuleKeys.add(moduleKey)) {
                continue;
            }

            activeStack.add(resolvedPath);
            Program moduleAst = parseSingleFile(
                    resolvedPath,
                    files.getOrDefault(resolvedPath, "")
            );
            processImports(
                    moduleAst,
                    resolvedPath,
                    files,
                    combinedStructs,
                    combinedFunctions,
                    combinedStatements,
                    structOrigins,
                    functionOrigins,
                    variableOrigins,
                    visitedModuleKeys,
                    activeStack
            );
            activeStack.remove(resolvedPath);

            String suggestedAlias = GrrTsImportResolver.deriveAliasFromPath(
                    importDecl.path()
            );

            if (importDecl.alias() == null) {
                for (StructDecl struct : moduleAst.structs()) {
                    combinedStructs.add(new StructDecl(
                            struct.name(),
                            struct.fields(),
                            resolvedPath,
                            struct.isExported(),
                            struct.line(),
                            struct.column()
                    ));

                    if (struct.isExported()) {
                        String existing = structOrigins.get(struct.name());

                        if (existing != null) {
                            moduleConflict(
                                    "struct '" + struct.name() + "'",
                                    struct.name(),
                                    resolvedPath,
                                    existing,
                                    importDecl,
                                    currentFilePath,
                                    suggestedAlias,
                                    "Struct"
                            );
                        } else {
                            structOrigins.put(struct.name(), resolvedPath);
                        }
                    }
                }

                for (FunctionDecl function : moduleAst.functions()) {
                    combinedFunctions.add(new FunctionDecl(
                            function.name(),
                            function.params(),
                            function.returnType(),
                            function.body(),
                            resolvedPath,
                            function.isExported(),
                            function.isNative(),
                            function.nativeSymbol(),
                            function.hasExplicitReturnType(),
                            function.line(),
                            function.column()
                    ));

                    if (function.isExported()) {
                        String existing = functionOrigins.get(
                                function.name()
                        );

                        if (existing != null) {
                            moduleConflict(
                                    "function '" + function.name() + "()'",
                                    function.name(),
                                    resolvedPath,
                                    existing,
                                    importDecl,
                                    currentFilePath,
                                    suggestedAlias,
                                    "Function"
                            );
                        } else {
                            functionOrigins.put(
                                    function.name(), resolvedPath
                            );
                        }
                    }
                }

                for (Stmt statement : moduleAst.statements()) {
                    if (statement instanceof VarDecl declaration) {
                        combinedStatements.add(new VarDecl(
                                declaration.isConst(),
                                declaration.name(),
                                declaration.typeName(),
                                declaration.arraySizeExpr(),
                                declaration.arrayDimensions(),
                                declaration.initializer(),
                                resolvedPath,
                                declaration.isExported(),
                                declaration.line(),
                                declaration.column()
                        ));

                        if (declaration.isExported()) {
                            String existing = variableOrigins.get(
                                    declaration.name()
                            );

                            if (existing != null) {
                                moduleConflict(
                                        "variable '" + declaration.name()
                                                + "'",
                                        declaration.name(),
                                        resolvedPath,
                                        existing,
                                        importDecl,
                                        currentFilePath,
                                        suggestedAlias,
                                        "Variable"
                                );
                                continue;
                            }

                            variableOrigins.put(
                                    declaration.name(), resolvedPath
                            );
                        }
                    } else {
                        combinedStatements.add(statement);
                    }
                }
            } else {
                Program namespaced = namespaceModuleAst(
                        moduleAst, importDecl.alias(), resolvedPath
                );
                combinedStructs.addAll(namespaced.structs());
                combinedFunctions.addAll(namespaced.functions());
                combinedStatements.addAll(namespaced.statements());
            }
        }
    }

    private void moduleConflict(
            String description,
            String name,
            String modulePath,
            String existingFile,
            ImportDecl importDecl,
            String importingFile,
            String suggestedAlias,
            String kind
    ) {
        String label = "Convert to 'import \"" + importDecl.path()
                + "\" as " + suggestedAlias + ";'";

        diagnose(
                "GRR-MOD-202",
                "Module Naming Conflict: " + description,
                kind + " '" + name + "' in '" + modulePath
                        + "' collides with '" + name + "' already defined "
                        + "in '" + existingFile + "'.",
                "Unqualified 'import \"" + importDecl.path()
                        + "\";' merges all top-level declarations into the "
                        + "global namespace.",
                "Use a namespaced import and reference '" + suggestedAlias
                        + "." + name + "'.",
                importDecl.line(),
                importDecl.column(),
                importDecl.column() + 1,
                importingFile,
                "unqualified import in " + importingFile,
                "error",
                "module",
                new DiagnosticSuggestion(
                        label,
                        importingFile,
                        importDecl.line(),
                        importDecl.path(),
                        suggestedAlias
                )
        );
    }

    private Program namespaceModuleAst(
            Program ast,
            String alias,
            String sourcePath
    ) {
        Set<String> moduleStructs = new HashSet<>();
        Set<String> moduleFunctions = new HashSet<>();
        Set<String> moduleVariables = new HashSet<>();

        for (StructDecl struct : ast.structs()) {
            moduleStructs.add(struct.name());
        }

        for (FunctionDecl function : ast.functions()) {
            moduleFunctions.add(function.name());
        }

        for (Stmt statement : ast.statements()) {
            if (statement instanceof VarDecl declaration) {
                moduleVariables.add(declaration.name());
            }
        }

        List<StructDecl> structs = new ArrayList<>();

        for (StructDecl struct : ast.structs()) {
            List<StructFieldDecl> fields = new ArrayList<>();

            for (StructFieldDecl field : struct.fields()) {
                fields.add(new StructFieldDecl(
                        field.name(),
                        qualifyType(
                                field.typeName(), alias, moduleStructs
                        ),
                        field.line(),
                        field.column()
                ));
            }

            structs.add(new StructDecl(
                    alias + "." + struct.name(),
                    fields,
                    sourcePath,
                    struct.isExported(),
                    struct.line(),
                    struct.column()
            ));
        }

        List<FunctionDecl> functions = new ArrayList<>();

        for (FunctionDecl function : ast.functions()) {
            Set<String> paramShadows = new HashSet<>();

            for (FunctionParam param : function.params()) {
                paramShadows.add(param.name());
            }

            List<FunctionParam> params = new ArrayList<>();

            for (FunctionParam param : function.params()) {
                List<Expr> dimensions = param.arrayDimensions() == null
                        ? List.of()
                        : param.arrayDimensions().stream()
                        .map(d -> rewriteExpr(
                                d, alias, moduleStructs,
                                moduleFunctions, moduleVariables, paramShadows
                        ))
                        .toList();

                params.add(new FunctionParam(
                        param.name(),
                        qualifyType(
                                param.typeName(), alias, moduleStructs
                        ),
                        dimensions,
                        param.line(),
                        param.column()
                ));
            }

            functions.add(new FunctionDecl(
                    alias + "." + function.name(),
                    params,
                    qualifyType(
                            function.returnType(), alias, moduleStructs
                    ),
                    (BlockStmt) rewriteStmt(
                            function.body(),
                            alias,
                            moduleStructs,
                            moduleFunctions,
                            moduleVariables,
                            paramShadows,
                            false,
                            sourcePath
                    ),
                    sourcePath,
                    function.isExported(),
                    function.isNative(),
                    function.nativeSymbol(),
                    function.hasExplicitReturnType(),
                    function.line(),
                    function.column()
            ));
        }

        List<Stmt> statements = new ArrayList<>();

        for (Stmt statement : ast.statements()) {
            statements.add(rewriteStmt(
                    statement,
                    alias,
                    moduleStructs,
                    moduleFunctions,
                    moduleVariables,
                    new HashSet<>(),
                    true,
                    sourcePath
            ));
        }

        return new Program(
                ast.imports(), structs, functions, statements,
                ast.line(), ast.column()
        );
    }

    private String qualifyType(
            String typeName,
            String alias,
            Set<String> moduleStructs
    ) {
        Matcher matcher = Pattern.compile("(\\[\\])+$").matcher(typeName);
        String arraySuffix = matcher.find() ? matcher.group() : "";
        String base = arraySuffix.isEmpty()
                ? typeName
                : typeName.substring(0, typeName.length()
                - arraySuffix.length());

        if (moduleStructs.contains(base)) {
            return alias + "." + base + arraySuffix;
        }

        return typeName;
    }

    private Expr rewriteExpr(
            Expr expr,
            String alias,
            Set<String> moduleStructs,
            Set<String> moduleFunctions,
            Set<String> moduleVariables,
            Set<String> localShadows
    ) {
        if (expr instanceof Identifier identifier) {
            if (!localShadows.contains(identifier.name())
                    && moduleVariables.contains(identifier.name())) {
                return new Identifier(
                        alias + "." + identifier.name(),
                        identifier.line(),
                        identifier.column()
                );
            }
            return identifier;
        }

        if (expr instanceof CallExpr call) {
            String callee = moduleFunctions.contains(call.callee())
                    ? alias + "." + call.callee()
                    : call.callee();
            List<Expr> args = new ArrayList<>();

            for (Expr arg : call.args()) {
                args.add(rewriteExpr(
                        arg, alias, moduleStructs, moduleFunctions,
                        moduleVariables, localShadows
                ));
            }

            return new CallExpr(
                    callee, args, call.line(), call.column()
            );
        }

        if (expr instanceof MemberExpr member) {
            return new MemberExpr(
                    rewriteExpr(
                            member.object(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    member.property(),
                    member.line(),
                    member.column()
            );
        }

        if (expr instanceof IndexExpr index) {
            return new IndexExpr(
                    rewriteExpr(
                            index.object(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    rewriteExpr(
                            index.index(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    index.line(),
                    index.column()
            );
        }

        if (expr instanceof BinaryExpr binary) {
            return new BinaryExpr(
                    binary.operator(),
                    rewriteExpr(
                            binary.left(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    rewriteExpr(
                            binary.right(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    binary.line(),
                    binary.column()
            );
        }

        if (expr instanceof UnaryExpr unary) {
            return new UnaryExpr(
                    unary.operator(),
                    rewriteExpr(
                            unary.operand(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    unary.line(),
                    unary.column()
            );
        }

        if (expr instanceof UpdateExpr update) {
            Expr rewritten = rewriteExpr(
                    update.target(), alias, moduleStructs,
                    moduleFunctions, moduleVariables, localShadows
            );
            return new UpdateExpr(
                    update.operator(),
                    rewritten instanceof LValue lvalue
                            ? lvalue
                            : update.target(),
                    update.prefix(),
                    update.line(),
                    update.column()
            );
        }

        if (expr instanceof ArrayLiteral literal) {
            List<Expr> elements = new ArrayList<>();

            for (Expr element : literal.elements()) {
                elements.add(rewriteExpr(
                        element, alias, moduleStructs, moduleFunctions,
                        moduleVariables, localShadows
                ));
            }

            return new ArrayLiteral(
                    elements, literal.line(), literal.column()
            );
        }

        if (expr instanceof NewArrayExpr newArray) {
            return new NewArrayExpr(
                    qualifyType(
                            newArray.elementType(), alias, moduleStructs
                    ),
                    rewriteExpr(
                            newArray.size(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    newArray.line(),
                    newArray.column()
            );
        }

        if (expr instanceof StructLiteral literal) {
            List<StructFieldInit> fields = new ArrayList<>();

            for (StructFieldInit field : literal.fields()) {
                fields.add(new StructFieldInit(
                        field.name(),
                        rewriteExpr(
                                field.value(), alias, moduleStructs,
                                moduleFunctions, moduleVariables, localShadows
                        ),
                        field.line(),
                        field.column()
                ));
            }

            return new StructLiteral(
                    fields, literal.line(), literal.column()
            );
        }

        if (expr instanceof CastExpr cast) {
            return new CastExpr(
                    rewriteExpr(
                            cast.expression(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    qualifyType(
                            cast.targetType(), alias, moduleStructs
                    ),
                    cast.line(),
                    cast.column()
            );
        }

        return expr;
    }

    private Stmt rewriteStmt(
            Stmt statement,
            String alias,
            Set<String> moduleStructs,
            Set<String> moduleFunctions,
            Set<String> moduleVariables,
            Set<String> localShadows,
            boolean topLevel,
            String sourcePath
    ) {
        if (statement instanceof VarDecl declaration) {
            String newName = topLevel
                    ? alias + "." + declaration.name()
                    : declaration.name();

            if (!topLevel) {
                localShadows.add(declaration.name());
            }

            List<Expr> dimensions = declaration.arrayDimensions() == null
                    ? List.of()
                    : declaration.arrayDimensions().stream()
                    .map(d -> rewriteExpr(
                            d, alias, moduleStructs, moduleFunctions,
                            moduleVariables, localShadows
                    ))
                    .toList();

            return new VarDecl(
                    declaration.isConst(),
                    newName,
                    qualifyType(
                            declaration.typeName(), alias, moduleStructs
                    ),
                    declaration.arraySizeExpr() == null
                            ? null
                            : rewriteExpr(
                            declaration.arraySizeExpr(), alias,
                            moduleStructs, moduleFunctions, moduleVariables,
                            localShadows
                    ),
                    dimensions,
                    declaration.initializer() == null
                            ? null
                            : rewriteExpr(
                            declaration.initializer(), alias,
                            moduleStructs, moduleFunctions, moduleVariables,
                            localShadows
                    ),
                    topLevel ? sourcePath : declaration.sourceFile(),
                    declaration.isExported(),
                    declaration.line(),
                    declaration.column()
            );
        }

        if (statement instanceof AssignStmt assignment) {
            Expr target = rewriteExpr(
                    assignment.target(), alias, moduleStructs,
                    moduleFunctions, moduleVariables, localShadows
            );
            return new AssignStmt(
                    target instanceof LValue lvalue
                            ? lvalue
                            : assignment.target(),
                    assignment.operator(),
                    rewriteExpr(
                            assignment.value(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    assignment.line(),
                    assignment.column()
            );
        }

        if (statement instanceof IfStmt ifStatement) {
            Stmt elseBranch = ifStatement.elseBranch() == null
                    ? null
                    : rewriteStmt(
                    ifStatement.elseBranch(), alias, moduleStructs,
                    moduleFunctions, moduleVariables,
                    new HashSet<>(localShadows), false, sourcePath
            );

            return new IfStmt(
                    rewriteExpr(
                            ifStatement.condition(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    (BlockStmt) rewriteStmt(
                            ifStatement.thenBranch(), alias, moduleStructs,
                            moduleFunctions, moduleVariables,
                            new HashSet<>(localShadows), false, sourcePath
                    ),
                    elseBranch,
                    ifStatement.line(),
                    ifStatement.column()
            );
        }

        if (statement instanceof WhileStmt whileStatement) {
            return new WhileStmt(
                    rewriteExpr(
                            whileStatement.condition(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    (BlockStmt) rewriteStmt(
                            whileStatement.body(), alias, moduleStructs,
                            moduleFunctions, moduleVariables,
                            new HashSet<>(localShadows), false, sourcePath
                    ),
                    whileStatement.line(),
                    whileStatement.column()
            );
        }

        if (statement instanceof DoWhileStmt doWhile) {
            return new DoWhileStmt(
                    (BlockStmt) rewriteStmt(
                            doWhile.body(), alias, moduleStructs,
                            moduleFunctions, moduleVariables,
                            new HashSet<>(localShadows), false, sourcePath
                    ),
                    rewriteExpr(
                            doWhile.condition(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    doWhile.line(),
                    doWhile.column()
            );
        }

        if (statement instanceof ForStmt forStatement) {
            Set<String> loopScope = new HashSet<>(localShadows);
            Stmt init = forStatement.init() == null
                    ? null
                    : rewriteStmt(
                    forStatement.init(), alias, moduleStructs,
                    moduleFunctions, moduleVariables, loopScope, false,
                    sourcePath
            );
            Expr condition = forStatement.condition() == null
                    ? null
                    : rewriteExpr(
                    forStatement.condition(), alias, moduleStructs,
                    moduleFunctions, moduleVariables, loopScope
            );
            Node update = null;

            if (forStatement.update() instanceof AssignStmt updateAssign) {
                update = rewriteStmt(
                        updateAssign, alias, moduleStructs, moduleFunctions,
                        moduleVariables, loopScope, false, sourcePath
                );
            } else if (forStatement.update() instanceof Expr updateExpr) {
                update = rewriteExpr(
                        updateExpr, alias, moduleStructs, moduleFunctions,
                        moduleVariables, loopScope
                );
            }

            return new ForStmt(
                    init,
                    condition,
                    update,
                    (BlockStmt) rewriteStmt(
                            forStatement.body(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, loopScope,
                            false, sourcePath
                    ),
                    forStatement.line(),
                    forStatement.column()
            );
        }

        if (statement instanceof ReturnStmt returnStatement) {
            return new ReturnStmt(
                    returnStatement.value() == null
                            ? null
                            : rewriteExpr(
                            returnStatement.value(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    returnStatement.line(),
                    returnStatement.column()
            );
        }

        if (statement instanceof BlockStmt block) {
            Set<String> blockScope = new HashSet<>(localShadows);
            List<Stmt> statements = new ArrayList<>();

            for (Stmt child : block.statements()) {
                statements.add(rewriteStmt(
                        child, alias, moduleStructs, moduleFunctions,
                        moduleVariables, blockScope, false, sourcePath
                ));
            }

            return new BlockStmt(
                    statements, block.line(), block.column()
            );
        }

        if (statement instanceof ExprStmt exprStatement) {
            return new ExprStmt(
                    rewriteExpr(
                            exprStatement.expression(), alias, moduleStructs,
                            moduleFunctions, moduleVariables, localShadows
                    ),
                    exprStatement.line(),
                    exprStatement.column()
            );
        }

        return statement;
    }

    private GrrTsCompilationResult buildResult(Program ast) {
        List<EmittedAsmLine> allLines = new ArrayList<>();
        int[] cursor = {1};

        Map<String, List<GlobalDataDeclaration>> sections =
                new LinkedHashMap<>();

        for (GlobalDataDeclaration declaration : globalDataDeclarations) {
            sections.computeIfAbsent(
                    declaration.sectionName, key -> new ArrayList<>()
            ).add(declaration);
        }

        for (Map.Entry<String, List<GlobalDataDeclaration>> entry
                : sections.entrySet()) {
            String sectionName = entry.getKey();
            EmittedAsmLine header = new EmittedAsmLine(
                    cursor[0]++, sectionName, sectionName
            );
            header.isCommentOrDirective = true;
            allLines.add(header);

            for (GlobalDataDeclaration declaration : entry.getValue()) {
                EmittedAsmLine line = new EmittedAsmLine(
                        cursor[0]++,
                        "  " + declaration.typeName + " "
                                + declaration.varName + " "
                                + declaration.valueStr,
                        sectionName
                );
                line.sourceLine = declaration.line;
                allLines.add(line);
            }

            EmittedAsmLine blank = new EmittedAsmLine(
                    cursor[0]++, "", sectionName
            );
            blank.isCommentOrDirective = true;
            allLines.add(blank);
        }

        appendSubroutine(
                allLines, cursor, "_global", "main entry point"
        );

        for (String subroutine : subroutineLines.keySet()) {
            if (subroutine.equals("_global")) continue;

            FunctionSignature signature = functions.values().stream()
                    .filter(f -> f.asmSubroutineName.equals(subroutine))
                    .findFirst()
                    .orElse(null);

            String comment = signature == null
                    ? null
                    : "(" + signature.params.stream()
                    .map(p -> p.name() + ": " + p.typeName())
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("") + ") -> " + signature.returnType;

            appendSubroutine(
                    allLines, cursor, subroutine, comment
            );
        }

        String assembly = allLines.stream()
                .map(line -> line.text)
                .reduce((a, b) -> a + "\n" + b)
                .orElse("");

        boolean hasErrors = diagnostics.stream()
                .anyMatch(d -> d.severity().equals("error"));

        return new GrrTsCompilationResult(
                !hasErrors,
                assembly,
                allLines,
                List.copyOf(diagnostics),
                new ArrayList<>(structs.values()),
                List.copyOf(localAllocations),
                List.copyOf(heapAllocations),
                List.copyOf(globalDataDeclarations),
                new ArrayList<>(functions.values()),
                ast
        );
    }

    private void appendSubroutine(
            List<EmittedAsmLine> allLines,
            int[] cursor,
            String subroutine,
            String headerComment
    ) {
        List<EmittedAsmLine> lines = subroutineLines.get(subroutine);

        if (lines == null) return;

        if (!allLines.isEmpty()) {
            EmittedAsmLine blank = new EmittedAsmLine(
                    cursor[0]++, "", subroutine
            );
            blank.isCommentOrDirective = true;
            allLines.add(blank);
        }

        String header = options.emitComments()
                && headerComment != null && !headerComment.isEmpty()
                ? "::" + subroutine + " ; " + headerComment
                : "::" + subroutine;

        EmittedAsmLine headerLine = new EmittedAsmLine(
                cursor[0]++, header, subroutine
        );
        headerLine.isCommentOrDirective = true;
        allLines.add(headerLine);

        for (EmittedAsmLine line : lines) {
            EmittedAsmLine copy = new EmittedAsmLine(
                    cursor[0]++, line.text, subroutine
            );
            copy.sourceLine = line.sourceLine;
            copy.sourceFile = line.sourceFile;
            copy.isCommentOrDirective = line.isCommentOrDirective;
            allLines.add(copy);
        }
    }
}
