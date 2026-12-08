package dev.akre.covenant.jolt;

import dev.akre.covenant.api.BoundOp;
import dev.akre.covenant.api.Type;
import dev.akre.covenant.api.TypeAttribute;
import dev.akre.covenant.api.TypeParameter;
import dev.akre.covenant.api.TypeSystem;
import tools.jackson.databind.JsonNode;
import com.bazaarvoice.jolt.common.PathElementBuilder;
import com.bazaarvoice.jolt.common.pathelement.*;
import com.bazaarvoice.jolt.common.tree.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.*;

public class JoltCovenantChecker {

    private final TypeSystem typeSystem;

    private static record Placement(Type type, boolean isMulti) {}

    public JoltCovenantChecker(TypeSystem typeSystem) {
        this.typeSystem = typeSystem;
    }

    public static class EvaluationFrame {
        private final Type typeContext;
        private final String[] matchGroups;
        private final boolean isMulti;

        public EvaluationFrame(Type typeContext, String[] matchGroups) {
            this(typeContext, matchGroups, false);
        }

        public EvaluationFrame(Type typeContext, String[] matchGroups, boolean isMulti) {
            this.typeContext = typeContext;
            this.matchGroups = matchGroups;
            this.isMulti = isMulti;
        }

        public Type getTypeContext() { return typeContext; }
        public String[] getMatchGroups() { return matchGroups; }
        public boolean isMulti() { return isMulti; }
    }

    private class LenientMatchedElement extends MatchedElement {
        private final List<String> keys;
        LenientMatchedElement(String key, List<String> subKeys) {
            super(key, subKeys);
            List<String> k = new ArrayList<>();
            k.add(key);
            if (subKeys != null) k.addAll(subKeys);
            this.keys = Collections.unmodifiableList(k);
        }
        @Override public String getSubKeyRef(int index) {
            String res = (index < 0 || index >= keys.size()) ? "" : keys.get(index);
            return res;
        }
        @Override public int getSubKeyCount() { return keys.size(); }
    }

    private WalkedPath createWalkedPath(List<EvaluationFrame> frameStack) {
        return createWalkedPath(frameStack, -1, null);
    }

    private WalkedPath createWalkedPath(List<EvaluationFrame> frameStack, int overrideFrameIndex, String[] overrideGroups) {
        WalkedPath walkedPath = new WalkedPath();
        for (int i = 0; i < frameStack.size(); i++) {
            EvaluationFrame frame = frameStack.get(i);
            String[] groups;
            if (i == overrideFrameIndex) {
                groups = overrideGroups;
            } else if (overrideFrameIndex >= 0 && i > overrideFrameIndex) {
                groups = frame.getMatchGroups().clone();
                for (int j = 0; j < groups.length; j++) {
                    groups[j] = groups[j] + "_derived_next";
                }
            } else {
                groups = frame.getMatchGroups();
            }
            List<String> subKeys = new ArrayList<>();
            for (int j = 1; j < groups.length; j++) {
                subKeys.add(groups[j]);
            }
            MatchedElement matchedElement = new LenientMatchedElement(groups[0], subKeys);
            walkedPath.add(wrapType(frame.getTypeContext()), matchedElement);
        }
        return walkedPath;
    }

    private Object wrapType(Type type) {
        if (type.is(TypeAttribute.ARRAY) || type.isArray()) {
            return new TypeList(type, typeSystem, this);
        }
        return new TypeMap(type, typeSystem, this);
    }

    public static class TypeMap extends AbstractMap<String, Object> {
        final Type type;
        final TypeSystem typeSystem;
        final JoltCovenantChecker checker;

        public TypeMap(Type type, TypeSystem typeSystem, JoltCovenantChecker checker) {
            this.type = type;
            this.typeSystem = typeSystem;
            this.checker = checker;
        }

        @Override public Object get(Object key) {
            Type t = checker.term(type, (String) key);
            if (t == null || t.isBottom()) return null;
            if (!t.is(TypeAttribute.OBJECT) && !t.is(TypeAttribute.ARRAY) && !t.isObject() && !t.isArray()) {
                return checker.getRepresentativeValue(t);
            }
            return checker.wrapType(t);
        }

        @Override public boolean containsKey(Object key) {
            Type t = checker.term(type, (String) key);
            return t != null && !t.isBottom();
        }

        @Override public Set<Entry<String, Object>> entrySet() { return Collections.emptySet(); }
    }

    public static class TypeList extends AbstractList<Object> {
        final Type type;
        final TypeSystem typeSystem;
        final JoltCovenantChecker checker;

        public TypeList(Type type, TypeSystem typeSystem, JoltCovenantChecker checker) {
            this.type = type;
            this.typeSystem = typeSystem;
            this.checker = checker;
        }

        @Override public Object get(int index) {
            Type t = checker.term(type, String.valueOf(index));
            if (t == null || t.isBottom()) return null;
            if (!t.is(TypeAttribute.OBJECT) && !t.is(TypeAttribute.ARRAY) && !t.isObject() && !t.isArray()) {
                return checker.getRepresentativeValue(t);
            }
            return checker.wrapType(t);
        }

        @Override public int size() {
            return 1000;
        }
    }

    public Type infer(Type inputSchema, JsonNode spec) {
        Map<String, List<Placement>> pathPlacements = new LinkedHashMap<>();
        List<EvaluationFrame> frameStack = new ArrayList<>();
        frameStack.add(new EvaluationFrame(inputSchema, new String[]{"root"}));
        
        traverse(inputSchema, spec, frameStack, pathPlacements);
        
        if (pathPlacements.isEmpty()) {
            return typeSystem.nil();
        }

        List<Type> finalPlacements = new ArrayList<>();
        for (Map.Entry<String, List<Placement>> entry : pathPlacements.entrySet()) {
            String path = entry.getKey();
            List<Placement> placements = entry.getValue();
            
            Type combinedType = typeSystem.unionAll(placements.stream().map(p -> p.type).toList());
            
            boolean anyMulti = false;
            for (Placement p : placements) {
                if (p.isMulti()) {
                    anyMulti = true;
                    break;
                }
            }

            if ((placements.size() > 1 || anyMulti) && !path.contains("[]") && !path.contains(".[]") && isStaticPath(path) && !path.contains("[#")) {
                path = path.isEmpty() ? "[]" : path + ".[]";
            }
            
            finalPlacements.add(buildNestedObjectFromPath(path, combinedType));
        }
        
        try {
            if (finalPlacements.isEmpty()) {
                return typeSystem.nil();
            }
            Type intersected = typeSystem.intersectAll(finalPlacements);
            return intersected.close();
        } catch (Exception e) {
            return typeSystem.nil();
        }
    }

    private Type buildArrayOf(List<Type> types) {
        return typeSystem.array(typeSystem.unionAll(types));
    }

    public boolean verify(Type inputSchema, JsonNode spec, Type expectedSchema) {
        Type inferred = infer(inputSchema, spec);
        return typeSystem.isAssignableTo(inferred, expectedSchema);
    }

    private void traverse(Type currentType, JsonNode specNode, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements) {
        if (specNode.isTextual()) {
            processLeafProjection(currentType, specNode.asText(), frameStack, pathPlacements);
        } else if (specNode.isArray()) {
            for (JsonNode element : specNode) {
                traverse(currentType, element, frameStack, pathPlacements);
            }
        } else if (specNode.isObject()) {
            Set<String> literalKeys = new HashSet<>();
            for (Map.Entry<String, JsonNode> field : specNode.properties()) {
                String rawSpecKey = field.getKey();
                String[] splitKeys = rawSpecKey.split("\\|");
                for (String specKey : splitKeys) {
                    MatchablePathElement pathElement = PathElementBuilder.buildMatchablePathElement(specKey);
                    if (pathElement instanceof LiteralPathElement literal) {
                        literalKeys.add(literal.getRawKey());
                    }
                }
            }

            for (Map.Entry<String, JsonNode> field : specNode.properties()) {
                String rawSpecKey = field.getKey();
                JsonNode subSpec = field.getValue();

                String[] splitKeys = rawSpecKey.split("\\|");
                for (String specKey : splitKeys) {
                    MatchablePathElement pathElement = PathElementBuilder.buildMatchablePathElement(specKey);
                    
                    if (pathElement instanceof TransposePathElement transpose) {
                        processTransposeMatch(currentType, transpose, subSpec, frameStack, pathPlacements);
                    } else if (pathElement instanceof AtPathElement at) {
                        processAtMatch(currentType, at, subSpec, frameStack, pathPlacements);
                    } else if (pathElement instanceof LiteralPathElement literal) {
                        processLiteralMatch(currentType, literal, subSpec, frameStack, pathPlacements);
                    } else if (pathElement instanceof StarPathElement star) {
                        processStarMatch(currentType, star, subSpec, frameStack, pathPlacements, literalKeys);
                    } else if (pathElement instanceof AmpPathElement amp) {
                        processAmpMatch(currentType, amp, subSpec, frameStack, pathPlacements, literalKeys);
                    } else if (pathElement instanceof DollarPathElement dollar) {
                        processDollarMatch(currentType, dollar, subSpec, frameStack, pathPlacements, literalKeys);
                    } else if (pathElement instanceof HashPathElement hash) {
                        processHashMatch(currentType, hash, subSpec, frameStack, pathPlacements);
                    }
                }
            }
        }
    }

    private boolean isStaticPath(String path) {
        return !path.contains("{{") && !path.contains("*");
    }

    private void processLeafProjection(Type matchedType, String rhsString, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements) {
        List<String> rhsParts = safeSplit(rhsString, ',');
        for (String rhs : rhsParts) {
            String trimmedRhs = rhs.trim();
            List<PathElement> outputPaths = PathElementBuilder.parseDotNotationRHS(trimmedRhs);
            
            List<String> paths0 = evaluateRhs(outputPaths, frameStack, -1);
            for (String path0 : paths0) {
                boolean convergent = true;
                for (int i = 0; i < frameStack.size(); i++) {
                    if (frameStack.get(i).isMulti()) {
                        List<String> paths1 = evaluateRhs(outputPaths, frameStack, i);
                        if (!paths1.contains(path0)) {
                            convergent = false;
                            break;
                        }
                    }
                }

                String finalPath = path0;
                boolean insideLoop = false;
                if (convergent) {
                    for (EvaluationFrame frame : frameStack) {
                        if (frame.isMulti()) {
                            insideLoop = true;
                            break;
                        }
                    }
                }

                pathPlacements.computeIfAbsent(finalPath, k -> new ArrayList<>()).add(new Placement(matchedType, insideLoop));
            }
        }
    }

    private List<String> evaluateRhs(List<PathElement> outputPaths, List<EvaluationFrame> frameStack, int loopFrameIndexToOverride) {
        WalkedPath walkedPath;
        if (loopFrameIndexToOverride >= 0) {
            String[] currentGroups = frameStack.get(loopFrameIndexToOverride).getMatchGroups();
            String[] nextGroups = currentGroups.clone();
            for (int j = 0; j < nextGroups.length; j++) {
                try {
                    int idx = Integer.parseInt(nextGroups[j]);
                    nextGroups[j] = String.valueOf(idx + 1);
                } catch (NumberFormatException e) {
                    nextGroups[j] = nextGroups[j] + "_next";
                }
            }
            walkedPath = createWalkedPath(frameStack, loopFrameIndexToOverride, nextGroups);
        } else {
            walkedPath = createWalkedPath(frameStack);
        }

        List<String> paths = new ArrayList<>();
        paths.add("");
        
        for (PathElement expression : outputPaths) {
            List<String> nextPaths = new ArrayList<>();
            List<String> segments = evaluateSegmentOptions(expression, walkedPath);
            if (segments.isEmpty()) return Collections.emptyList();
            
            for (String path : paths) {
                for (String segment : segments) {
                    String formattedSegment = formatSegment(expression, segment);
                    StringBuilder sb = new StringBuilder(path);
                    if (sb.length() > 0) sb.append(".");
                    sb.append(formattedSegment);
                    nextPaths.add(sb.toString());
                }
            }
            paths = nextPaths;
        }
        return paths;
    }

    private String formatSegment(PathElement expression, String segment) {
        if (expression instanceof ArrayPathElement) {
            if (expression.getRawKey().contains("#")) return "[]";
            if (!segment.startsWith("[")) return "[" + segment + "]";
            return segment;
        } else {
            return segment.replace("\\", "\\\\").replace(".", "\\.");
        }
    }

    private List<String> evaluateSegmentOptions(PathElement expression, WalkedPath walkedPath) {
        try {
            if (expression instanceof EvaluatablePathElement evaluatable) {
                if (expression instanceof TransposePathElement transpose) {
                    com.bazaarvoice.jolt.common.Optional<Object> opt = transpose.objectEvaluate(walkedPath);
                    if (opt.isPresent()) {
                        Type t = unwrapType(opt.get());
                        return expandForMatch(t).stream()
                                .map(this::getRepresentativeValue)
                                .collect(Collectors.toList());
                    }
                } else {
                    String segment = evaluatable.evaluate(walkedPath);
                    if (segment != null) return List.of(segment);
                }
                if (expression instanceof ArrayPathElement) return List.of("*");
                return Collections.emptyList();
            } else {
                return List.of(expression.getRawKey());
            }
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }


    private List<EvaluationFrame> refineStack(List<EvaluationFrame> stack) {
        List<EvaluationFrame> refined = new ArrayList<>(stack);
        for (int i = refined.size() - 2; i >= 0; i--) {
            EvaluationFrame parentFrame = refined.get(i);
            EvaluationFrame childFrame = refined.get(i + 1);
            String key = childFrame.getMatchGroups()[0];

            Type childType = childFrame.getTypeContext();
            Type parentType = parentFrame.getTypeContext();

            Type refinedParentType = parentType;

            try {
                if (key.equals("*")) {
                    if (parentType.is(TypeAttribute.ARRAY) || parentType.isArray()) {
                        refinedParentType = typeSystem.intersect(parentType, typeSystem.array(childType));
                    }
                } else if (key.matches("\\d+")) {
                    if (parentType.is(TypeAttribute.ARRAY) || parentType.isArray()) {
                        Type constraint = typeSystem.template("Array").construct(List.of(
                                new TypeParameter.Positional(childType, Integer.parseInt(key), true),
                                new TypeParameter.Spread(typeSystem.top())));
                        refinedParentType = typeSystem.intersect(parentType, constraint);
                    } else {
                        Type constraint = typeSystem.object(
                                new TypeParameter.Named(childType, key, false),
                                new TypeParameter.Spread(typeSystem.top()));
                        refinedParentType = typeSystem.intersect(parentType, constraint);
                    }
                } else {
                    Type constraint = typeSystem.object(
                            new TypeParameter.Named(childType, key, false),
                            new TypeParameter.Spread(typeSystem.top()));
                    refinedParentType = typeSystem.intersect(parentType, constraint);
                }
            } catch (Exception e) { /* ignoring exception to fallback to parentType */ }

            if (refinedParentType == null || refinedParentType.isBottom()) {
                 refinedParentType = parentType;
            }

            refined.set(i, new EvaluationFrame(refinedParentType, parentFrame.getMatchGroups(), parentFrame.isMulti()));
        }
        return refined;
    }
    private void processLiteralMatch(Type currentType, LiteralPathElement literal, JsonNode subSpec, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements) {
        String key = literal.getRawKey();
        Type childType = narrowNonNull(term(currentType, key));
        if (childType != null && !childType.isBottom()) {
            List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
            nextStack.add(new EvaluationFrame(childType, new String[]{key}));
                nextStack = refineStack(nextStack);
            traverse(childType, subSpec, nextStack, pathPlacements);
        }
    }

    private void processStarMatch(Type currentType, StarPathElement star, JsonNode subSpec, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements, Set<String> literalKeys) {
        Set<String> allInputKeys = extractKeys(currentType);
        WalkedPath walkedPath = createWalkedPath(frameStack);
        boolean matchedAny = false;
        
        for (String key : allInputKeys) {
            if (literalKeys.contains(key)) continue;

            MatchedElement match = star.match(key, walkedPath);
            if (match != null) {
                Type childType = narrowNonNull(term(currentType, key));
                if (childType != null && !childType.isBottom()) {
                    matchedAny = true;
                    List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
                    nextStack.add(new EvaluationFrame(childType, getGroups(match), true));
                nextStack = refineStack(nextStack);
                    traverse(childType, subSpec, nextStack, pathPlacements);
                }
            }
        }
        
        if (!matchedAny) {
            if (currentType.is(TypeAttribute.ARRAY) || currentType.isArray()) {
                Type valueType = currentType.valueType();
                if (!valueType.isBottom()) {
                    MatchedElement match = star.match("0", walkedPath);
                    if (match != null) {
                        List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
                        nextStack.add(new EvaluationFrame(valueType, getGroups(match), true));
                        nextStack = refineStack(nextStack);
                        traverse(valueType, subSpec, nextStack, pathPlacements);
                    }
                }
            } else if (currentType.isPrimitive()) {
                String valStr = getRepresentativeValue(currentType);
                MatchedElement match = star.match(valStr, walkedPath);
                if (match == null) {
                    match = star.match(star.getRawKey(), walkedPath);
                }
                if (match != null) {
                    List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
                    nextStack.add(new EvaluationFrame(currentType, getGroups(match), true));
                    traverse(currentType, subSpec, nextStack, pathPlacements);
                }
            }
        }
    }

    private void processAmpMatch(Type currentType, AmpPathElement amp, JsonNode subSpec, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements, Set<String> literalKeys) {
        WalkedPath walkedPath = createWalkedPath(frameStack);
        String key = null;
        try {
            key = amp.evaluate(walkedPath);
        } catch (Exception e) { /* ignoring exception to fallback to parentType */ }
        
        if (key != null) {
            if (literalKeys.contains(key)) return;

            Type childType = narrowNonNull(term(currentType, key));
            if (childType != null && !childType.isBottom()) {
                List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
                nextStack.add(new EvaluationFrame(childType, new String[]{key}));
                nextStack = refineStack(nextStack);
                traverse(childType, subSpec, nextStack, pathPlacements);
            }
        }
    }

    private void processTransposeMatch(Type currentType, TransposePathElement transpose, JsonNode subSpec, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements) {
        WalkedPath walkedPath = createWalkedPath(frameStack);
        com.bazaarvoice.jolt.common.Optional<Object> optional = transpose.objectEvaluate(walkedPath);
        if (optional.isPresent()) {
            Object val = optional.get();
            Type lookupValue = narrowNonNull(unwrapType(val));
            if (lookupValue != null && !lookupValue.isBottom()) {
                List<Type> branches = expandForMatch(lookupValue);
                for (Type branch : branches) {
                    List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
                    String matchGroup = getRepresentativeValue(branch);
                    nextStack.add(new EvaluationFrame(currentType, new String[]{matchGroup}));
                    nextStack = refineStack(nextStack);
                    traverse(branch, subSpec, nextStack, pathPlacements);
                }
            }
        }
    }

    private List<Type> expandForMatch(Type type) {
        List<Type> branches = type.unionBranches();
        if (branches.size() > 1) {
            return branches;
        }
        if ("Bool".equals(type.nominalName().orElse(null)) && type.literalValue().isEmpty()) {
            Type boolType = typeSystem.type("Bool");
            return List.of(
                    typeSystem.literal(boolType, true),
                    typeSystem.literal(boolType, false));
        }
        return List.of(type);
    }

    private void processAtMatch(Type currentType, AtPathElement at, JsonNode subSpec, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements) {
        Type narrowed = narrowNonNull(currentType);
        if (narrowed != null && !narrowed.isBottom()) {
            List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
            String[] parentGroups = frameStack.get(frameStack.size() - 1).getMatchGroups();
            String[] groups = new String[parentGroups.length];
            System.arraycopy(parentGroups, 0, groups, 0, parentGroups.length);
            groups[0] = at.getRawKey();
            nextStack.add(new EvaluationFrame(narrowed, groups));
            nextStack = refineStack(nextStack);
            traverse(narrowed, subSpec, nextStack, pathPlacements);
        }
    }

    private void processDollarMatch(Type currentType, DollarPathElement dollar, JsonNode subSpec, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements, Set<String> literalKeys) {
        WalkedPath walkedPath = createWalkedPath(frameStack);
        MatchedElement match = null;
        try {
            match = dollar.match("", walkedPath);
        } catch (Exception e) { /* ignoring exception to fallback to parentType */ }
        
        if (match != null) {
            String key = match.getRawKey();
            if (literalKeys.contains(key)) return;

            Type keyType = typeSystem.type("String");
            List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
            // Dollar match should push the matched key value into the frame
            nextStack.add(new EvaluationFrame(currentType, getGroups(match)));
                nextStack = refineStack(nextStack);
            traverse(keyType, subSpec, nextStack, pathPlacements);
        }
    }

    private void processHashMatch(Type currentType, HashPathElement hash, JsonNode subSpec, List<EvaluationFrame> frameStack, Map<String, List<Placement>> pathPlacements) {
        WalkedPath walkedPath = createWalkedPath(frameStack);
        MatchedElement match = null;
        try {
            match = hash.match("", walkedPath);
        } catch (Exception e) { /* ignoring exception to fallback to parentType */ }
        
        if (match != null) {
            String val = match.getRawKey();
            Type valType = typeSystem.literal(typeSystem.type("String"), val);
            List<EvaluationFrame> nextStack = new ArrayList<>(frameStack);
            // Hash match should push the literal value into the frame
            nextStack.add(new EvaluationFrame(currentType, new String[]{val}));
                nextStack = refineStack(nextStack);
            traverse(valType, subSpec, nextStack, pathPlacements);
        }
    }

    private String[] getGroups(MatchedElement match) {
        String[] groups = new String[match.getSubKeyCount()];
        for (int i = 0; i < groups.length; i++) {
            groups[i] = match.getSubKeyRef(i);
        }
        return groups;
    }

    private Type unwrapType(Object obj) {
        if (obj == null) return null;
        if (obj instanceof TypeMap tm) return tm.type;
        if (obj instanceof TypeList tl) return tl.type;
        if (obj instanceof Type t) return t;
        if (obj instanceof String s) {
            if (s.startsWith("{{TYPE:") && s.endsWith("}}")) {
                String name = s.substring(7, s.length() - 2);
                try { return typeSystem.type(name); } catch (Exception e) { /* ignoring exception to fallback to parentType */ }
                return typeSystem.top();
            }
            if (s.startsWith("{{REGEX:") && s.endsWith("}}")) {
                String regex = s.substring(8, s.length() - 2);
                return typeSystem.matching(regex);
            }
            if (s.matches("-?\\d+(\\.\\d+)?") || s.equals("true") || s.equals("false")) {
                return typeSystem.expression(s);
            }
            return typeSystem.literal(typeSystem.type("String"), s);
        }
        if (obj instanceof Boolean b) {
            return typeSystem.literal(typeSystem.type("Bool"), b);
        }
        if (obj instanceof Number n) {
            return typeSystem.expression(n.toString());
        }
        return null;
    }

    private List<String> safeSplit(String s, char target) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            
            if (c == target && depth == 0) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }

    private Type narrowNonNull(Type type) {
        if (type == null) return null;
        List<Type> branches = type.unionBranches();
        if (branches.size() > 1) {
            Type nil = typeSystem.nil();
            List<Type> nonNullMembers = branches.stream()
                    .filter(m -> !m.equals(nil))
                    .toList();
            if (nonNullMembers.isEmpty()) return type;
            if (nonNullMembers.size() < branches.size()) {
                return typeSystem.unionAll(nonNullMembers);
            }
        }
        return type;
    }

    private String getRepresentativeValue(Type type) {
        String repr = type.repr();
        if (repr.startsWith("'") && repr.endsWith("'")) {
            return repr.substring(1, repr.length() - 1);
        }
        if (repr.matches("-?\\d+(\\.\\d+)?") || repr.equals("true") || repr.equals("false")) return repr;

        Type narrowed = narrowNonNull(type);

        Optional<String> eqValue = narrowed.literalValue();
        if (eqValue.isPresent()) {
            return eqValue.get();
        }

        Optional<String> regex = narrowed.regexPattern();
        if (regex.isPresent()) {
            return "{{REGEX:" + regex.get() + "}}";
        }

        Optional<String> nomName = narrowed.nominalName();
        if (nomName.isPresent()) {
            String name = nomName.get();
            if (name.equals("String") || name.equals("Number") || name.equals("Bool")
                    || name.equals("Int") || name.equals("Float") || name.equals("Null")
                    || name.equals("Any") || name.equals("top")) {
                return "{{TYPE:" + name + "}}";
            }
        }

        return "{{TYPE:Any}}";
    }

    private Type buildNestedObjectFromPath(String path, Type leafType) {
        Type current = leafType;
        List<String> segments = splitLiteralPath(path);
        for (int i = segments.size() - 1; i >= 0; i--) {
            String seg = segments.get(i);
            if (seg.equals("[]") || (seg.startsWith("[") && seg.endsWith("]"))) {
                current = typeSystem.template("Array").construct(List.of(new TypeParameter.Positional(current, 0, true)));
            } else {
                String sub = unescape(seg);
                if (sub.equals("*") || sub.contains("*") || sub.equals("{{TYPE:Any}}") || sub.equals("{{TYPE:top}}")) {
                    String pattern = "/.*/";
                    if (sub.contains("*") && !sub.equals("*")) {
                         pattern = "/^" + sub.replace("*", ".*") + "$/";
                    }
                    current = typeSystem.template("Object").construct(List.of(
                        new TypeParameter.Constrained(current, "matches", pattern, true),
                        new TypeParameter.Spread(typeSystem.top())
                    ));
                } else if (sub.startsWith("{{TYPE:")) {
                    String name = sub.substring(7, sub.length() - 2);
                    String pattern;
                    if (name.equals("String") || name.equals("Any") || name.equals("top")) {
                        pattern = "/.*/";
                    } else if (name.equals("Bool")) {
                        pattern = "/^(true|false)$/";
                    } else if (name.equals("Number") || name.equals("Int") || name.equals("Float")) {
                        pattern = "/^[0-9]+(\\.[0-9]+)?$/";
                    } else {
                        pattern = "'" + name.replace("'", "''") + "'";
                    }
                    current = typeSystem.template("Object").construct(List.of(
                        new TypeParameter.Constrained(current, "matches", pattern, true),
                        new TypeParameter.Spread(typeSystem.top())
                    ));
                } else if (sub.startsWith("{{REGEX:")) {
                    String regex = sub.substring(8, sub.length() - 2);
                    current = typeSystem.template("Object").construct(List.of(
                        new TypeParameter.Constrained(current, "matches", "/" + regex + "/", true),
                        new TypeParameter.Spread(typeSystem.top())
                    ));
                } else {
                    current = typeSystem.template("Object").construct(List.of(
                        new TypeParameter.Named(current, sub, false),
                        new TypeParameter.Spread(typeSystem.top())
                    ));
                }
            }
        }
        return current;
    }

    private Type term(Type type, String key) {
        if (type.isBottom()) return type;

        if (key.equals("*")) {
            var objOpt = type.asObject();
            if (objOpt.isPresent()) {
                List<Type> constrained = objOpt.get().constrainedProperties().stream()
                        .map(TypeParameter::type)
                        .toList();
                if (!constrained.isEmpty()) {
                    return typeSystem.unionAll(constrained);
                }
            }
            return type.valueType();
        }

        if (type.nominalName().isPresent() && !type.isBottom()) {
            if (type.isTop() || (!key.equals("*") && !type.is(TypeAttribute.OBJECT) && !type.is(TypeAttribute.ARRAY))) {
                return type;
            }
        }

        if (type.isPrimitive()) {
            if (key.matches("-?\\d+(\\.\\d+)?")) {
                return typeSystem.intersect(type, typeSystem.numericBound(BoundOp.EQ, new BigDecimal(key)));
            }
            if (key.equals("true") || key.equals("false")) {
                return typeSystem.intersect(type, typeSystem.booleanBound(BoundOp.EQ, Boolean.parseBoolean(key)));
            }
            return typeSystem.intersect(type, typeSystem.stringBound(BoundOp.EQ, key));
        }

        return type.termAt(key);
    }

    private Set<String> extractKeys(Type type) {
        Set<String> keys = new LinkedHashSet<>();
        collectKeys(type, keys);
        return keys;
    }

    private void collectKeys(Type type, Set<String> keys) {
        List<Type> branches = type.unionBranches();
        if (branches.size() > 1) {
            for (Type member : branches) {
                collectKeys(member, keys);
            }
            return;
        }
        var objOpt = type.asObject();
        if (objOpt.isPresent()) {
            Type.ObjectView obj = objOpt.get();
            for (TypeParameter.Named n : obj.namedProperties()) {
                keys.add(n.name());
            }
            if (!obj.constrainedProperties().isEmpty() || obj.isOpen()) {
                keys.add("*");
            }
            return;
        }
        if (type.isArray()) {
            keys.add("0");
            keys.add("*");
        }
    }

    private List<String> splitLiteralPath(String path) {
        if (path.isEmpty()) return List.of();
        List<String> segments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '\\' && !escaped) {
                escaped = true;
                current.append(c);
            } else if (c == '.' && !escaped) {
                segments.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
                escaped = false;
            }
        }
        segments.add(current.toString());
        return segments;
    }

    private String unescape(String s) {
        return s.replace("\\.", ".").replace("\\\\", "\\");
    }
}
