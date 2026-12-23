package dev.akre.covenant.jsonpath;

import org.antlr.v4.runtime.tree.ParseTree;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * Validates RFC 9535 static constraints beyond the ABNF grammar:
 * <ul>
 *     <li>I-JSON integer bounds {@code [-(2^53)+1, (2^53)-1]} on index and slice selectors</li>
 *     <li>Function extension registry, arity, and {@code ValueType}/{@code LogicalType}/{@code NodesType} rules</li>
 * </ul>
 */
public final class JsonPathStaticValidator {

    public static final BigInteger MIN_EXACT_INT = BigInteger.valueOf(-(1L << 53) + 1);
    public static final BigInteger MAX_EXACT_INT = BigInteger.valueOf((1L << 53) - 1);

    public enum ExprType {
        VALUE_TYPE,
        LOGICAL_TYPE,
        NODES_TYPE
    }

    public record FunctionSignature(List<ExprType> paramTypes, ExprType returnType) {}

    private static final Map<String, FunctionSignature> BUILTIN_FUNCTIONS = Map.of(
            "length", new FunctionSignature(List.of(ExprType.VALUE_TYPE), ExprType.VALUE_TYPE),
            "count", new FunctionSignature(List.of(ExprType.NODES_TYPE), ExprType.VALUE_TYPE),
            "match", new FunctionSignature(List.of(ExprType.VALUE_TYPE, ExprType.VALUE_TYPE), ExprType.LOGICAL_TYPE),
            "search", new FunctionSignature(List.of(ExprType.VALUE_TYPE, ExprType.VALUE_TYPE), ExprType.LOGICAL_TYPE),
            "value", new FunctionSignature(List.of(ExprType.NODES_TYPE), ExprType.VALUE_TYPE));

    private JsonPathStaticValidator() {}

    public static void validate(JsonPathParser.Jsonpath_queryContext tree) {
        validateNode(tree);
    }

    public static long parseExactInt(String text) {
        BigInteger value;
        try {
            value = new BigInteger(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer: " + text, e);
        }
        if (value.compareTo(MIN_EXACT_INT) < 0 || value.compareTo(MAX_EXACT_INT) > 0) {
            throw new IllegalArgumentException("Integer out of RFC 9535 exact range: " + text);
        }
        return value.longValue();
    }

    public static boolean isSingularQuery(JsonPathParser.Filter_queryContext ctx) {
        JsonPathParser.SegmentsContext segments =
                ctx.rel_query() != null ? ctx.rel_query().segments() : ctx.abs_query().segments();
        for (JsonPathParser.SegmentContext seg : segments.segment()) {
            if (seg.descendant_segment() != null) {
                return false;
            }
            JsonPathParser.Child_segmentContext child = seg.child_segment();
            if (child.wildcard_selector() != null) {
                return false;
            }
            if (child.bracketed_selection() != null) {
                List<JsonPathParser.SelectorContext> selectors = child.bracketed_selection().selector();
                if (selectors.size() != 1) {
                    return false;
                }
                JsonPathParser.SelectorContext sel = selectors.getFirst();
                if (sel.name_selector() == null && sel.index_selector() == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void validateNode(ParseTree node) {
        if (node instanceof JsonPathParser.Index_selectorContext idx) {
            parseExactInt(idx.INT().getText());
        } else if (node instanceof JsonPathParser.Slice_selectorContext slice) {
            if (slice.start != null) parseExactInt(slice.start.getText());
            if (slice.end != null) parseExactInt(slice.end.getText());
            if (slice.step != null) parseExactInt(slice.step.getText());
        } else if (node instanceof JsonPathParser.Test_exprContext testExpr) {
            if (testExpr.function_expr() != null) {
                ExprType ret = validateFunctionExpr(testExpr.function_expr());
                if (ret != ExprType.LOGICAL_TYPE && ret != ExprType.NODES_TYPE) {
                    throw new IllegalArgumentException(
                            "Function returning " + ret + " cannot be used as a test-expr: " + testExpr.getText());
                }
                return; // already validated function arguments recursively
            }
        } else if (node instanceof JsonPathParser.ComparableContext comparable) {
            if (comparable.function_expr() != null) {
                ExprType ret = validateFunctionExpr(comparable.function_expr());
                if (ret != ExprType.VALUE_TYPE) {
                    throw new IllegalArgumentException(
                            "Function returning " + ret + " cannot be used in comparison: " + comparable.getText());
                }
                return; // already validated function arguments recursively
            }
        } else if (node instanceof JsonPathParser.Function_exprContext funcExpr) {
            validateFunctionExpr(funcExpr);
            return;
        }

        for (int i = 0; i < node.getChildCount(); i++) {
            validateNode(node.getChild(i));
        }
    }

    private static ExprType validateFunctionExpr(JsonPathParser.Function_exprContext ctx) {
        String name = ctx.function_name().getText();
        FunctionSignature sig = BUILTIN_FUNCTIONS.get(name);
        if (sig == null) {
            throw new IllegalArgumentException("Unknown JSONPath function extension: " + name);
        }

        List<JsonPathParser.Function_argumentContext> args = ctx.function_argument();
        if (args.size() != sig.paramTypes().size()) {
            throw new IllegalArgumentException(
                    "Function '" + name + "' expects " + sig.paramTypes().size() + " arguments, got " + args.size());
        }

        for (int i = 0; i < args.size(); i++) {
            validateFunctionArgument(name, i, args.get(i), sig.paramTypes().get(i));
        }

        return sig.returnType();
    }

    private static void validateFunctionArgument(
            String funcName, int index, JsonPathParser.Function_argumentContext arg, ExprType expected) {
        if (arg.literal() != null) {
            if (expected != ExprType.VALUE_TYPE) {
                throw new IllegalArgumentException(
                        "Function '" + funcName + "' arg " + index + " expects " + expected + ", got literal");
            }
            return;
        }

        if (arg.filter_query() != null) {
            validateNode(arg.filter_query());
            switch (expected) {
                case NODES_TYPE, LOGICAL_TYPE -> {
                    // Any filter-query is NodesType and converts to LogicalType
                }
                case VALUE_TYPE -> {
                    if (!isSingularQuery(arg.filter_query())) {
                        throw new IllegalArgumentException(
                                "Function '" + funcName + "' arg " + index + " expects ValueType (singular query), got non-singular query: "
                                        + arg.getText());
                    }
                }
            }
            return;
        }

        if (arg.function_expr() != null) {
            ExprType actual = validateFunctionExpr(arg.function_expr());
            boolean compatible = (actual == expected)
                    || (actual == ExprType.NODES_TYPE && expected == ExprType.LOGICAL_TYPE);
            if (!compatible) {
                throw new IllegalArgumentException(
                        "Function '" + funcName + "' arg " + index + " expects " + expected + ", got " + actual);
            }
            return;
        }

        if (arg.logical_expr() != null) {
            validateNode(arg.logical_expr());
            if (expected != ExprType.LOGICAL_TYPE) {
                throw new IllegalArgumentException(
                        "Function '" + funcName + "' arg " + index + " expects " + expected + ", got LogicalType");
            }
        }
    }
}
