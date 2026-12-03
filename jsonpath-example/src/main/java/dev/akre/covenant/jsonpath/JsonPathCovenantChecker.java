package dev.akre.covenant.jsonpath;

import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.types.AbstractTypeSystem;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.tree.ParseTree;

import java.util.List;

public class JsonPathCovenantChecker {

    private static final BaseErrorListener THROWING_ERROR_LISTENER = new BaseErrorListener() {
        @Override
        public void syntaxError(
                Recognizer<?, ?> recognizer,
                Object offendingSymbol,
                int line,
                int charPositionInLine,
                String msg,
                RecognitionException e) {
            throw new IllegalArgumentException(
                    "Invalid JSONPath syntax at line " + line + ":" + charPositionInLine + ": " + msg, e);
        }
    };

    private final AbstractTypeSystem typeSystem;
    private final boolean wrapDefinitePathsInNodelist;

    public JsonPathCovenantChecker(boolean wrapDefinitePathsInNodelist) {
        this.typeSystem = JsonPathTypeSystem.INSTANCE;
        this.wrapDefinitePathsInNodelist = wrapDefinitePathsInNodelist;
    }

    /**
     * Parses and statically validates a JSONPath query according to RFC 9535.
     *
     * @throws IllegalArgumentException if the query violates RFC 9535 grammar, integer bounds, or function type rules.
     */
    public JsonPathParser.Jsonpath_queryContext parseAndValidate(String jsonPathExpr) {
        if (jsonPathExpr == null) {
            throw new IllegalArgumentException("JSONPath expression must not be null");
        }
        JsonPathLexer lexer = new JsonPathLexer(CharStreams.fromString(jsonPathExpr));
        lexer.removeErrorListeners();
        lexer.addErrorListener(THROWING_ERROR_LISTENER);

        CommonTokenStream tokens = new CommonTokenStream(lexer);
        JsonPathParser parser = new JsonPathParser(tokens);
        parser.removeErrorListeners();
        parser.addErrorListener(THROWING_ERROR_LISTENER);

        JsonPathParser.Jsonpath_queryContext tree = parser.jsonpath_query();
        JsonPathStaticValidator.validate(tree);
        return tree;
    }

    public Type infer(Type inputSchema, String jsonPathExpr) {
        JsonPathParser.Jsonpath_queryContext tree = parseAndValidate(jsonPathExpr);

        JsonPathEvaluatorVisitor visitor = new JsonPathEvaluatorVisitor(typeSystem, inputSchema);
        Type inferredType = visitor.visit(tree);

        // Wrapping rules for Nodelists based on definite/indefinite paths
        if (isIndefinitePath(tree) || wrapDefinitePathsInNodelist) {
            if (inferredType.isBottom()) {
                return typeSystem.template("Nodelist").construct(List.of());
            }
            if (!typeSystem.expression("Nodelist").isAssignableFrom(inferredType)) {
                inferredType = typeSystem.template("Nodelist")
                        .construct(List.of(new TypeParameter.Positional(inferredType, 0, false)));
            }
        }

        return inferredType;
    }

    public boolean verify(Type inputSchema, String jsonPathExpr, Type expectedSchema) {
        Type inferredSchema = infer(inputSchema, jsonPathExpr);
        return expectedSchema.isAssignableFrom(inferredSchema);
    }

    private boolean isIndefinitePath(JsonPathParser.Jsonpath_queryContext tree) {
        return checkIndefinite(tree);
    }

    private boolean checkIndefinite(ParseTree tree) {
        if (tree instanceof JsonPathParser.Descendant_segmentContext
                || tree instanceof JsonPathParser.Wildcard_selectorContext
                || tree instanceof JsonPathParser.Slice_selectorContext
                || tree instanceof JsonPathParser.Filter_selectorContext) {
            return true;
        }
        if (tree instanceof JsonPathParser.Bracketed_selectionContext bracket
                && bracket.selector().size() > 1) {
            return true;
        }
        for (int i = 0; i < tree.getChildCount(); i++) {
            if (checkIndefinite(tree.getChild(i))) {
                return true;
            }
        }
        return false;
    }
}
