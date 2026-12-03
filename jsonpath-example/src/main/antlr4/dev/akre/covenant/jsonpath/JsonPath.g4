grammar JsonPath;

jsonpath_query
    : '$' segments EOF
    ;

segments
    : (S? segment)*
    ;

segment
    : child_segment
    | descendant_segment
    ;

child_segment
    : bracketed_selection
    | '.' (wildcard_selector | member_name_shorthand)
    ;

descendant_segment
    : '..' (bracketed_selection | wildcard_selector | member_name_shorthand)
    ;

bracketed_selection
    : '[' S? selector (S? ',' S? selector)* S? ']'
    ;

selector
    : name_selector
    | wildcard_selector
    | slice_selector
    | index_selector
    | filter_selector
    ;

name_selector
    : STRING_LITERAL
    ;

wildcard_selector
    : '*'
    ;

index_selector
    : INT
    ;

slice_selector
    : (start=INT S?)? ':' S? (end=INT S?)? (':' (S? step=INT)?)?
    ;

filter_selector
    : '?' S? logical_expr
    ;

logical_expr
    : logical_or_expr
    ;

logical_or_expr
    : logical_and_expr (S? '||' S? logical_and_expr)*
    ;

logical_and_expr
    : basic_expr (S? '&&' S? basic_expr)*
    ;

basic_expr
    : paren_expr
    | comparison_expr
    | test_expr
    ;

paren_expr
    : (notOp='!' S?)? '(' S? logical_expr S? ')'
    ;

test_expr
    : (notOp='!' S?)? (filter_query | function_expr)
    ;

filter_query
    : rel_query
    | abs_query
    ;

rel_query
    : '@' segments
    ;

abs_query
    : '$' segments
    ;

comparison_expr
    : left=comparable S? cmp_op S? right=comparable
    ;

cmp_op
    : '=='
    | '!='
    | '<='
    | '>='
    | '<'
    | '>'
    ;

comparable
    : literal
    | singular_query
    | function_expr
    ;

literal
    : number
    | STRING_LITERAL
    | TRUE
    | FALSE
    | NULL
    ;

number
    : INT
    | MINUS_ZERO
    | NUMBER
    ;

singular_query
    : rel_singular_query
    | abs_singular_query
    ;

rel_singular_query
    : '@' singular_query_segments
    ;

abs_singular_query
    : '$' singular_query_segments
    ;

singular_query_segments
    : (S? (name_segment | index_segment))*
    ;

name_segment
    : '[' S? name_selector S? ']'
    | '.' member_name_shorthand
    ;

index_segment
    : '[' S? index_selector S? ']'
    ;

function_expr
    : function_name '(' S? (function_argument (S? ',' S? function_argument)* S?)? ')'
    ;

function_name
    : TRUE
    | FALSE
    | NULL
    | FUNC_NAME
    ;

function_argument
    : literal
    | filter_query
    | function_expr
    | logical_expr
    ;

member_name_shorthand
    : TRUE
    | FALSE
    | NULL
    | FUNC_NAME
    | MEMBER_NAME
    ;

// RFC 9535 Lexer Rules

S
    : [ \t\n\r]+
    ;

TRUE  : 'true' ;
FALSE : 'false' ;
NULL  : 'null' ;

STRING_LITERAL
    : '"' (DOUBLE_UNESCAPED | '\\' ('"' | ESCAPABLE))* '"'
    | '\'' (SINGLE_UNESCAPED | '\\' ('\'' | ESCAPABLE))* '\''
    ;

fragment DOUBLE_UNESCAPED
    : [\u0020-\u0021\u0023-\u005B\u005D-\uD7FF\uE000-\uFFFF\u{10000}-\u{10FFFF}]
    ;

fragment SINGLE_UNESCAPED
    : [\u0020-\u0026\u0028-\u005B\u005D-\uD7FF\uE000-\uFFFF\u{10000}-\u{10FFFF}]
    ;

fragment ESCAPABLE
    : [bfnrt/\\]
    | 'u' HEXCHAR
    ;

fragment HEXCHAR
    : NON_SURROGATE
    | HIGH_SURROGATE '\\u' LOW_SURROGATE
    ;

fragment NON_SURROGATE
    : [0-9a-cA-Ce-fE-F] HEXDIG HEXDIG HEXDIG
    | [dD] [0-7] HEXDIG HEXDIG
    ;

fragment HIGH_SURROGATE
    : [dD] [89aAbB] HEXDIG HEXDIG
    ;

fragment LOW_SURROGATE
    : [dD] [c-fC-F] HEXDIG HEXDIG
    ;

fragment HEXDIG
    : [0-9a-fA-F]
    ;

INT
    : '0'
    | '-'? [1-9] [0-9]*
    ;

MINUS_ZERO
    : '-0'
    ;

NUMBER
    : ('0' | '-'? [1-9] [0-9]* | '-0') ('.' [0-9]+)? ([eE] [+-]? [0-9]+)?
    ;

FUNC_NAME
    : [a-z] [a-z0-9_]*
    ;

MEMBER_NAME
    : NAME_FIRST NAME_CHAR*
    ;

fragment NAME_FIRST
    : [a-zA-Z_]
    | [\u0080-\uD7FF\uE000-\uFFFF\u{10000}-\u{10FFFF}]
    ;

fragment NAME_CHAR
    : NAME_FIRST
    | [0-9]
    ;
