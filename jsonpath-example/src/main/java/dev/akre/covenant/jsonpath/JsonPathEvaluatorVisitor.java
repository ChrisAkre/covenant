package dev.akre.covenant.jsonpath;

import dev.akre.covenant.api.BoundOp;
import dev.akre.covenant.api.PropertyPresence;
import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.api.TypeSystem;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates a parsed RFC 9535 JSONPath AST against a Covenant input {@link Type} to infer the
 * element type of the resulting nodelist, using solely the {@link dev.akre.covenant.api} surface.
 */
public class JsonPathEvaluatorVisitor extends JsonPathBaseVisitor<Type> {

    private final TypeSystem typeSystem;
    private final Type rootContext;
    private Type currentContext;

    public JsonPathEvaluatorVisitor(TypeSystem typeSystem, Type rootContext) {
        this.typeSystem = typeSystem;
        this.rootContext = rootContext;
        this.currentContext = rootContext;
    }

    @Override
    public Type visitJsonpath_query(JsonPathParser.Jsonpath_queryContext ctx) {
        this.currentContext = rootContext;
        return evaluateSegments(rootContext, ctx.segments());
    }

    private Type evaluateSegments(Type start, JsonPathParser.SegmentsContext segmentsCtx) {
        Type result = start;
        for (JsonPathParser.SegmentContext segment : segmentsCtx.segment()) {
            Type prev = this.currentContext;
            this.currentContext = result;
            result = visit(segment);
            this.currentContext = prev;
        }
        return result;
    }

    @Override
    public Type visitChild_segment(JsonPathParser.Child_segmentContext ctx) {
        if (ctx.bracketed_selection() != null) {
            return visit(ctx.bracketed_selection());
        } else if (ctx.wildcard_selector() != null) {
            return currentContext.allChildren();
        } else if (ctx.member_name_shorthand() != null) {
            return currentContext.property(ctx.member_name_shorthand().getText());
        }
        return typeSystem.bottom();
    }

    @Override
    public Type visitDescendant_segment(JsonPathParser.Descendant_segmentContext ctx) {
        Type selfAndDescendants = currentContext.descendants();
        Type prev = this.currentContext;
        this.currentContext = selfAndDescendants;
        try {
            if (ctx.bracketed_selection() != null) {
                return visit(ctx.bracketed_selection());
            } else if (ctx.wildcard_selector() != null) {
                return selfAndDescendants.allChildren();
            } else if (ctx.member_name_shorthand() != null) {
                return selfAndDescendants.property(ctx.member_name_shorthand().getText());
            }
            return typeSystem.bottom();
        } finally {
            this.currentContext = prev;
        }
    }

    @Override
    public Type visitBracketed_selection(JsonPathParser.Bracketed_selectionContext ctx) {
        List<Type> selectedTypes = new ArrayList<>();
        for (JsonPathParser.SelectorContext selector : ctx.selector()) {
            Type selected = visit(selector);
            if (selected != null && !selected.isBottom()) {
                selectedTypes.add(selected);
            }
        }
        return typeSystem.unionAll(selectedTypes);
    }

    @Override
    public Type visitName_selector(JsonPathParser.Name_selectorContext ctx) {
        String propName = unescapeStringLiteral(ctx.STRING_LITERAL().getText());
        return currentContext.property(propName);
    }

    @Override
    public Type visitWildcard_selector(JsonPathParser.Wildcard_selectorContext ctx) {
        return currentContext.allChildren();
    }

    @Override
    public Type visitIndex_selector(JsonPathParser.Index_selectorContext ctx) {
        long index = JsonPathStaticValidator.parseExactInt(ctx.INT().getText());
        return currentContext.elementAt(index);
    }

    @Override
    public Type visitSlice_selector(JsonPathParser.Slice_selectorContext ctx) {
        Long start = ctx.start != null ? JsonPathStaticValidator.parseExactInt(ctx.start.getText()) : null;
        Long end = ctx.end != null ? JsonPathStaticValidator.parseExactInt(ctx.end.getText()) : null;
        long step = ctx.step != null ? JsonPathStaticValidator.parseExactInt(ctx.step.getText()) : 1L;
        return currentContext.slice(start, end, step);
    }

    @Override
    public Type visitFilter_selector(JsonPathParser.Filter_selectorContext ctx) {
        // RFC 9535: filter selector iterates over elements of arrays AND member values of objects.
        // Filtering each individual element/property type before unioning preserves per-element precision
        // (e.g. preventing unionObject from merging fields across distinct objects before narrowing).
        List<Type> candidates = currentContext.childCandidates();
        if (candidates.isEmpty()) {
            return typeSystem.bottom();
        }

        List<Type> survivors = new ArrayList<>();
        for (Type candidate : candidates) {
            for (Type member : candidate.unionBranches()) {
                Type narrowed = narrowCandidateByLogicalExpr(member, ctx.logical_expr());
                if (!narrowed.isBottom()) {
                    survivors.add(narrowed);
                }
            }
        }
        return typeSystem.unionAll(survivors);
    }

    // --- FILTER NARROWING ---

    private Type narrowCandidateByLogicalExpr(Type candidate, JsonPathParser.Logical_exprContext ctx) {
        return narrowByLogicalOr(candidate, ctx.logical_or_expr());
    }

    private Type narrowByLogicalOr(Type candidate, JsonPathParser.Logical_or_exprContext ctx) {
        List<Type> branches = new ArrayList<>();
        for (JsonPathParser.Logical_and_exprContext branch : ctx.logical_and_expr()) {
            Type narrowed = narrowByLogicalAnd(candidate, branch);
            if (!narrowed.isBottom()) {
                branches.add(narrowed);
            }
        }
        return typeSystem.unionAll(branches);
    }

    private Type narrowByLogicalAnd(Type candidate, JsonPathParser.Logical_and_exprContext ctx) {
        Type current = candidate;
        for (JsonPathParser.Basic_exprContext basic : ctx.basic_expr()) {
            current = narrowByBasicExpr(current, basic);
            if (current.isBottom()) {
                return typeSystem.bottom();
            }
        }
        return current;
    }

    private Type narrowByBasicExpr(Type candidate, JsonPathParser.Basic_exprContext ctx) {
        if (ctx.paren_expr() != null) {
            JsonPathParser.Paren_exprContext paren = ctx.paren_expr();
            if (paren.notOp == null) {
                return narrowCandidateByLogicalExpr(candidate, paren.logical_expr());
            }
            return narrowByNegatedLogicalExpr(candidate, paren.logical_expr());
        }
        if (ctx.comparison_expr() != null) {
            return narrowByComparison(candidate, ctx.comparison_expr(), false);
        }
        if (ctx.test_expr() != null) {
            return narrowByTestExpr(candidate, ctx.test_expr());
        }
        return candidate;
    }

    private Type narrowByNegatedLogicalExpr(Type candidate, JsonPathParser.Logical_exprContext ctx) {
        // De Morgan over OR: !(A || B) == !A && !B
        Type current = candidate;
        for (JsonPathParser.Logical_and_exprContext andBranch : ctx.logical_or_expr().logical_and_expr()) {
            // De Morgan over AND: !(X && Y) == !X || !Y
            List<Type> orBranches = new ArrayList<>();
            for (JsonPathParser.Basic_exprContext basic : andBranch.basic_expr()) {
                Type negatedBasic = narrowByNegatedBasicExpr(current, basic);
                if (!negatedBasic.isBottom()) {
                    orBranches.add(negatedBasic);
                }
            }
            current = typeSystem.unionAll(orBranches);
            if (current.isBottom()) {
                return typeSystem.bottom();
            }
        }
        return current;
    }

    private Type narrowByNegatedBasicExpr(Type candidate, JsonPathParser.Basic_exprContext ctx) {
        if (ctx.paren_expr() != null) {
            JsonPathParser.Paren_exprContext paren = ctx.paren_expr();
            if (paren.notOp != null) {
                // !(!(E)) == E
                return narrowCandidateByLogicalExpr(candidate, paren.logical_expr());
            }
            return narrowByNegatedLogicalExpr(candidate, paren.logical_expr());
        }
        if (ctx.comparison_expr() != null) {
            return narrowByComparison(candidate, ctx.comparison_expr(), true);
        }
        if (ctx.test_expr() != null) {
            return narrowByTestExpr(candidate, ctx.test_expr(), ctx.test_expr().notOp == null);
        }
        return candidate;
    }

    private Type narrowByTestExpr(Type candidate, JsonPathParser.Test_exprContext ctx) {
        return narrowByTestExpr(candidate, ctx, ctx.notOp != null);
    }

    private Type narrowByTestExpr(Type candidate, JsonPathParser.Test_exprContext ctx, boolean negated) {
        if (ctx.filter_query() != null) {
            JsonPathParser.Filter_queryContext fq = ctx.filter_query();
            Type evaluated = evaluateFilterQuery(candidate, fq);
            if (!negated) {
                // Existence test: node survives only if the query can produce at least one node
                if (evaluated.isBottom()) {
                    return typeSystem.bottom();
                }
                // For relative path on an open object, narrow to require the accessed path
                if (fq.rel_query() != null && JsonPathStaticValidator.isSingularQuery(fq)) {
                    List<PathStep> steps = extractStepsFromFilterQuery(fq);
                    if (allNamedSteps(steps) && !steps.isEmpty()) {
                        return intersectPathConstraint(candidate, steps, typeSystem.top());
                    }
                }
                return candidate;
            } else {
                // Negated existence test: only eliminate if the path is guaranteed to exist
                if (isGuaranteedNonEmpty(candidate, fq)) {
                    return typeSystem.bottom();
                }
                return candidate;
            }
        }

        if (ctx.function_expr() != null) {
            return narrowByBooleanFunction(candidate, ctx.function_expr(), negated);
        }

        return candidate;
    }

    private Type narrowByBooleanFunction(
            Type candidate, JsonPathParser.Function_exprContext ctx, boolean negated) {
        String name = ctx.function_name().getText();
        if (!negated && (name.equals("match") || name.equals("search"))) {
            JsonPathParser.Function_argumentContext strArg = ctx.function_argument(0);
            // RFC 9535 §2.4.6-2.4.7: match() and search() return true only when the first argument is a String
            Type stringBound = typeSystem.type("String");
            if (strArg.filter_query() != null && strArg.filter_query().rel_query() != null
                    && JsonPathStaticValidator.isSingularQuery(strArg.filter_query())) {
                List<PathStep> steps = extractStepsFromFilterQuery(strArg.filter_query());
                if (steps.isEmpty()) {
                    return candidate.intersect(stringBound);
                } else if (allNamedSteps(steps)) {
                    return intersectPathConstraint(candidate, steps, stringBound);
                }
            } else if (strArg.literal() != null && strArg.literal().STRING_LITERAL() == null) {
                // match/search on non-string literal always returns false
                return typeSystem.bottom();
            }
        }
        return candidate;
    }

    private Type narrowByComparison(
            Type candidate, JsonPathParser.Comparison_exprContext ctx, boolean negated) {
        String op = ctx.cmp_op().getText();
        if (negated) {
            op = negateComparisonOp(op);
            if (op == null) {
                // Negating <, <=, >, >= is NOT equivalent to >=, >, <=, < in RFC 9535
                // because incomparable types / Nothing make both `<` and `>=` false.
                return candidate;
            }
        }

        Type narrowed = applyDirectedComparison(candidate, ctx.left, ctx.right, op);
        if (narrowed.isBottom()) {
            return typeSystem.bottom();
        }
        return applyDirectedComparison(narrowed, ctx.right, ctx.left, flipComparisonOp(op));
    }

    private Type applyDirectedComparison(
            Type candidate,
            JsonPathParser.ComparableContext subject,
            JsonPathParser.ComparableContext other,
            String op) {
        // Case 1: relative singular query compared against a literal
        if (subject.singular_query() != null && subject.singular_query().rel_singular_query() != null) {
            List<PathStep> steps = extractStepsFromSingularQuery(subject.singular_query());
            if (other.literal() != null) {
                return narrowRelativePathAgainstLiteral(candidate, steps, other.literal(), op);
            }
        }

        // Case 2: value(@.path) compared against a literal (when @.path is singular)
        if (subject.function_expr() != null
                && subject.function_expr().function_name().getText().equals("value")
                && other.literal() != null) {
            JsonPathParser.Function_argumentContext arg = subject.function_expr().function_argument(0);
            if (arg.filter_query() != null && arg.filter_query().rel_query() != null
                    && JsonPathStaticValidator.isSingularQuery(arg.filter_query())) {
                List<PathStep> steps = extractStepsFromFilterQuery(arg.filter_query());
                return narrowRelativePathAgainstLiteral(candidate, steps, other.literal(), op);
            }
        }

        // Case 3: length(@.path) compared against a numeric literal
        if (subject.function_expr() != null
                && subject.function_expr().function_name().getText().equals("length")
                && other.literal() != null
                && other.literal().number() != null) {
            JsonPathParser.Function_argumentContext arg = subject.function_expr().function_argument(0);
            if (arg.filter_query() != null && arg.filter_query().rel_query() != null
                    && JsonPathStaticValidator.isSingularQuery(arg.filter_query())) {
                return narrowLengthComparison(
                        candidate,
                        extractStepsFromFilterQuery(arg.filter_query()),
                        other.literal().number().getText(),
                        op);
            }
        }

        // Case 4: count(@.path) > 0 or >= 1 implies existence
        if (subject.function_expr() != null
                && subject.function_expr().function_name().getText().equals("count")
                && other.literal() != null
                && other.literal().number() != null) {
            BigDecimal n = new BigDecimal(other.literal().number().getText());
            boolean requiresNonEmpty = (op.equals(">") && n.compareTo(BigDecimal.ZERO) >= 0)
                    || (op.equals(">=") && n.compareTo(BigDecimal.ONE) >= 0)
                    || (op.equals("==") && n.compareTo(BigDecimal.ONE) >= 0);
            if (requiresNonEmpty) {
                JsonPathParser.Function_argumentContext arg = subject.function_expr().function_argument(0);
                if (arg.filter_query() != null) {
                    Type evaluated = evaluateFilterQuery(candidate, arg.filter_query());
                    if (evaluated.isBottom()) {
                        return typeSystem.bottom();
                    }
                }
            }
        }

        return candidate;
    }

    private Type narrowRelativePathAgainstLiteral(
            Type candidate, List<PathStep> steps, JsonPathParser.LiteralContext lit, String op) {
        if (op.equals("!=")) {
            // In RFC 9535, Nothing != literal is true, so only narrow when the path is guaranteed to exist
            if (!isRelativePathGuaranteedPresent(candidate, steps)) {
                return candidate;
            }
            Type targetType = steps.isEmpty() ? candidate : evaluatePathSteps(candidate, steps);
            Type narrowedTarget = excludeLiteral(targetType, lit);
            if (narrowedTarget.isBottom()) {
                return typeSystem.bottom();
            }
            if (steps.isEmpty()) {
                return narrowedTarget;
            }
            if (allNamedSteps(steps)) {
                return intersectPathConstraint(candidate, steps, narrowedTarget);
            }
            return candidate;
        }

        Type bound = literalComparisonBound(lit, op);
        if (bound == null) {
            return typeSystem.bottom();
        }
        if (steps.isEmpty()) {
            return candidate.intersect(bound);
        }
        if (allNamedSteps(steps)) {
            return intersectPathConstraint(candidate, steps, bound);
        }
        // Path includes index steps: verify that evaluating the path can intersect with the bound
        Type evaluated = evaluatePathSteps(candidate, steps);
        if (evaluated.intersect(bound).isBottom()) {
            return typeSystem.bottom();
        }
        return candidate;
    }

    /**
     * Soundly excludes values equal to {@code lit} from {@code source} by dispatching on JSON
     * base type, keeping disjoint branches untouched without attaching cross-type negations.
     */
    private Type excludeLiteral(Type source, JsonPathParser.LiteralContext lit) {
        Type literalType = literalToType(lit);
        List<Type> survivors = new ArrayList<>();
        for (Type member : source.unionBranches()) {
            Type narrowed;
            if (member.isTop()) {
                narrowed = excludeLiteralFromTop(lit);
            } else if (literalType.isAssignableFrom(member)) {
                narrowed = typeSystem.bottom();
            } else if (lit.NULL() != null) {
                narrowed = typeSystem.type("Null").isAssignableFrom(member) ? typeSystem.bottom() : member;
            } else if (lit.TRUE() != null || lit.FALSE() != null) {
                if (typeSystem.type("Bool").isAssignableFrom(member)) {
                    boolean otherVal = lit.FALSE() != null;
                    narrowed = member.intersect(typeSystem.literal(typeSystem.type("Bool"), otherVal));
                } else {
                    narrowed = member;
                }
            } else if (lit.number() != null) {
                if (typeSystem.type("Number").isAssignableFrom(member)) {
                    BigDecimal val = new BigDecimal(lit.number().getText());
                    narrowed = member.intersect(typeSystem.numericBound(BoundOp.NEQ, val));
                } else {
                    narrowed = member;
                }
            } else if (lit.STRING_LITERAL() != null) {
                if (typeSystem.type("String").isAssignableFrom(member)) {
                    String val = unescapeStringLiteral(lit.STRING_LITERAL().getText());
                    narrowed = member.intersect(typeSystem.stringBound(BoundOp.NEQ, val));
                } else {
                    narrowed = member;
                }
            } else {
                narrowed = member;
            }
            if (!narrowed.isBottom()) {
                survivors.add(narrowed);
            }
        }
        return typeSystem.unionAll(survivors);
    }

    private Type excludeLiteralFromTop(JsonPathParser.LiteralContext lit) {
        Type jsonUnion = typeSystem.union(
                typeSystem.type("Null"),
                typeSystem.type("Bool"),
                typeSystem.type("Number"),
                typeSystem.type("String"),
                typeSystem.type("Array"),
                typeSystem.type("Object"));
        return excludeLiteral(jsonUnion, lit);
    }

    private Type literalComparisonBound(JsonPathParser.LiteralContext lit, String op) {
        if (op.equals("==")) {
            return literalToType(lit);
        }

        // Ordering comparisons: <, <=, >, >=
        // Note: in RFC 9535, `a <= b` is `(a < b) || (a == b)` and `a >= b` is `(b < a) || (a == b)`.
        boolean inclusive = op.equals("<=") || op.equals(">=");
        if (lit.number() != null) {
            BigDecimal val = new BigDecimal(lit.number().getText());
            return typeSystem.type("Number").intersect(typeSystem.numericBound(toBoundOp(op), val));
        }

        if (lit.STRING_LITERAL() != null) {
            String val = unescapeStringLiteral(lit.STRING_LITERAL().getText());
            return typeSystem.type("String").intersect(typeSystem.stringBound(toBoundOp(op), val));
        }

        // For true/false/null: strict < and > are always false; <= and >= hold iff equal!
        if (inclusive) {
            return literalToType(lit);
        }
        return null; // unsatisfiable -> bottom
    }

    private Type literalToType(JsonPathParser.LiteralContext lit) {
        if (lit.number() != null) {
            BigDecimal val = new BigDecimal(lit.number().getText());
            // Use Number (not Int/Float) because RFC 9535 treats 1 == 1.0 as true
            return typeSystem.literal(typeSystem.type("Number"), val);
        }
        if (lit.STRING_LITERAL() != null) {
            String val = unescapeStringLiteral(lit.STRING_LITERAL().getText());
            return typeSystem.literal(typeSystem.type("String"), val);
        }
        if (lit.TRUE() != null) {
            return typeSystem.literal(typeSystem.type("Bool"), true);
        }
        if (lit.FALSE() != null) {
            return typeSystem.literal(typeSystem.type("Bool"), false);
        }
        if (lit.NULL() != null) {
            return typeSystem.nil();
        }
        return typeSystem.top();
    }

    private Type narrowLengthComparison(Type candidate, List<PathStep> steps, String numberText, String op) {
        if (op.equals("!=")) {
            return candidate;
        }
        Type targetType = steps.isEmpty() ? candidate : evaluatePathSteps(candidate, steps);
        if (targetType.isBottom()) {
            return typeSystem.bottom();
        }
        // Only apply length constraint when the target is known to be String or Array
        // (length() also works on Objects in RFC 9535, where Covenant's length constraint does not apply)
        Type stringOrArray = typeSystem.type("String").union(typeSystem.type("Array"));
        if (!stringOrArray.isAssignableFrom(targetType)) {
            return candidate;
        }

        BigDecimal val = new BigDecimal(numberText);
        Type lcType = toLengthConstraintType(op, val);
        if (lcType == null) {
            return candidate;
        }
        if (steps.isEmpty()) {
            return candidate.intersect(lcType);
        }
        if (allNamedSteps(steps)) {
            return intersectPathConstraint(candidate, steps, lcType);
        }
        return targetType.intersect(lcType).isBottom() ? typeSystem.bottom() : candidate;
    }

    private Type toLengthConstraintType(String op, BigDecimal val) {
        try {
            if (val.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0
                    || val.compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)) < 0) {
                return null;
            }
            boolean isInt = val.remainder(BigDecimal.ONE).signum() == 0;
            return switch (op) {
                case "==" -> isInt && val.intValue() >= 0 ? typeSystem.exactLength(val.intValue()) : null;
                case ">=" -> {
                    int min = (int) Math.max(0, Math.ceil(val.doubleValue()));
                    yield typeSystem.minLength(min);
                }
                case ">" -> {
                    int min = (int) Math.max(0, Math.floor(val.doubleValue()) + 1);
                    yield typeSystem.minLength(min);
                }
                case "<=" -> {
                    int max = (int) Math.floor(val.doubleValue());
                    yield max >= 0 ? typeSystem.maxLength(max) : null;
                }
                case "<" -> {
                    int max = (int) Math.ceil(val.doubleValue()) - 1;
                    yield max >= 0 ? typeSystem.maxLength(max) : null;
                }
                default -> null;
            };
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Type intersectPathConstraint(Type candidate, List<PathStep> steps, Type leafConstraint) {
        Type currentConstraint = leafConstraint;
        for (int i = steps.size() - 1; i >= 0; i--) {
            String propName = steps.get(i).name();
            currentConstraint = typeSystem.object(
                    TypeParameter.named(propName, currentConstraint),
                    TypeParameter.spread(typeSystem.top()));
        }
        return candidate.intersect(currentConstraint);
    }

    private Type evaluateFilterQuery(Type candidate, JsonPathParser.Filter_queryContext fq) {
        if (fq.rel_query() != null) {
            return evaluateSegments(candidate, fq.rel_query().segments());
        } else {
            return evaluateSegments(rootContext, fq.abs_query().segments());
        }
    }

    private boolean isGuaranteedNonEmpty(Type candidate, JsonPathParser.Filter_queryContext fq) {
        if (!JsonPathStaticValidator.isSingularQuery(fq)) {
            return false;
        }
        Type start = fq.rel_query() != null ? candidate : rootContext;
        List<PathStep> steps = extractStepsFromFilterQuery(fq);
        return isRelativePathGuaranteedPresent(start, steps);
    }

    private boolean isRelativePathGuaranteedPresent(Type start, List<PathStep> steps) {
        Type current = start;
        for (PathStep step : steps) {
            if (step.isName()) {
                var objOpt = current.asObject();
                if (objOpt.isEmpty()) {
                    return false;
                }
                Type.ObjectView obj = objOpt.get();
                if (obj.propertyPresence(step.name()) != PropertyPresence.REQUIRED) {
                    return false;
                }
                // In Covenant's structural object subtyping, a field whose type accepts Null
                // may be absent from a matching object (e.g. Object<d: String> <: Object<a: Null | String, d: String>).
                Type fieldType = obj.property(step.name());
                if (fieldType.isAssignableFrom(typeSystem.type("Null"))) {
                    return false;
                }
                current = fieldType;
            } else {
                var arrOpt = current.asArray();
                if (arrOpt.isEmpty()) {
                    return false;
                }
                Type.ArrayView arr = arrOpt.get();
                List<Type> prefix = arr.prefixElements();
                long idx = step.index();
                if (arr.isFixedLength()) {
                    long eff = idx >= 0 ? idx : prefix.size() + idx;
                    if (eff < 0 || eff >= prefix.size()) {
                        return false;
                    }
                    current = prefix.get((int) eff);
                } else if (idx >= 0 && idx < prefix.size()) {
                    Type elemType = prefix.get((int) idx);
                    if (elemType.isAssignableFrom(typeSystem.type("Null"))) {
                        return false;
                    }
                    current = elemType;
                } else {
                    return false;
                }
            }
        }
        return !current.isBottom();
    }

    // --- PATH STEP HELPERS ---

    private record PathStep(String name, Long index) {
        boolean isName() {
            return name != null;
        }
    }

    private boolean allNamedSteps(List<PathStep> steps) {
        for (PathStep s : steps) {
            if (!s.isName()) return false;
        }
        return true;
    }

    private List<PathStep> extractStepsFromSingularQuery(JsonPathParser.Singular_queryContext ctx) {
        JsonPathParser.Singular_query_segmentsContext segs =
                ctx.rel_singular_query() != null
                        ? ctx.rel_singular_query().singular_query_segments()
                        : ctx.abs_singular_query().singular_query_segments();
        List<PathStep> steps = new ArrayList<>();
        for (int i = 0; i < segs.getChildCount(); i++) {
            var child = segs.getChild(i);
            if (child instanceof JsonPathParser.Name_segmentContext ns) {
                String name = ns.member_name_shorthand() != null
                        ? ns.member_name_shorthand().getText()
                        : unescapeStringLiteral(ns.name_selector().STRING_LITERAL().getText());
                steps.add(new PathStep(name, null));
            } else if (child instanceof JsonPathParser.Index_segmentContext is) {
                long idx = JsonPathStaticValidator.parseExactInt(is.index_selector().INT().getText());
                steps.add(new PathStep(null, idx));
            }
        }
        return steps;
    }

    private List<PathStep> extractStepsFromFilterQuery(JsonPathParser.Filter_queryContext fq) {
        JsonPathParser.SegmentsContext segs =
                fq.rel_query() != null ? fq.rel_query().segments() : fq.abs_query().segments();
        List<PathStep> steps = new ArrayList<>();
        for (JsonPathParser.SegmentContext seg : segs.segment()) {
            JsonPathParser.Child_segmentContext child = seg.child_segment();
            if (child.member_name_shorthand() != null) {
                steps.add(new PathStep(child.member_name_shorthand().getText(), null));
            } else if (child.bracketed_selection() != null) {
                JsonPathParser.SelectorContext sel = child.bracketed_selection().selector(0);
                if (sel.name_selector() != null) {
                    steps.add(new PathStep(unescapeStringLiteral(sel.name_selector().STRING_LITERAL().getText()), null));
                } else if (sel.index_selector() != null) {
                    steps.add(new PathStep(null, JsonPathStaticValidator.parseExactInt(sel.index_selector().INT().getText())));
                }
            }
        }
        return steps;
    }

    private Type evaluatePathSteps(Type start, List<PathStep> steps) {
        Type current = start;
        for (PathStep step : steps) {
            current = step.isName() ? current.property(step.name()) : current.elementAt(step.index());
            if (current.isBottom()) {
                return typeSystem.bottom();
            }
        }
        return current;
    }

    private static BoundOp toBoundOp(String op) {
        return switch (op) {
            case "<" -> BoundOp.LT;
            case "<=" -> BoundOp.LTE;
            case ">" -> BoundOp.GT;
            case ">=" -> BoundOp.GTE;
            case "==" -> BoundOp.EQ;
            case "!=" -> BoundOp.NEQ;
            default -> throw new IllegalStateException("Unexpected op: " + op);
        };
    }

    private static String flipComparisonOp(String op) {
        return switch (op) {
            case "<" -> ">";
            case "<=" -> ">=";
            case ">" -> "<";
            case ">=" -> "<=";
            case "==" -> "==";
            case "!=" -> "!=";
            default -> op;
        };
    }

    private static String negateComparisonOp(String op) {
        return switch (op) {
            case "==" -> "!=";
            case "!=" -> "==";
            default -> null;
        };
    }

    /**
     * Unescapes a valid RFC 9535 single- or double-quoted string literal, including UTF-16 surrogate pairs.
     */
    public static String unescapeStringLiteral(String quoted) {
        String inner = quoted.substring(1, quoted.length() - 1);
        StringBuilder sb = new StringBuilder(inner.length());
        for (int i = 0; i < inner.length(); i++) {
            char ch = inner.charAt(i);
            if (ch == '\\' && i + 1 < inner.length()) {
                char esc = inner.charAt(++i);
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\'' -> sb.append('\'');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        int codeUnit = Integer.parseInt(inner.substring(i + 1, i + 5), 16);
                        sb.append((char) codeUnit);
                        i += 4;
                    }
                    default -> throw new IllegalArgumentException("Invalid escape sequence: \\" + esc);
                }
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }
}
