package bridge;

import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;
import java.util.regex.Pattern;

/** Small numeric language. No user code, reflection or external state. */
final class Expression {
    interface Node {
        double at(double x, double y, double z);
        // -1 empty, +1 solid, 0 requires sampling. Only proven bounds are used.
        default int classify(double x,double y,double z,double size) { return 0; }
    }
    record Constant(double value) implements Node {
        public double at(double x,double y,double z) { return value; }
        public int classify(double x,double y,double z,double size) { return value==0 ? -1 : 1; }
    }
    private static final Pattern NUMBER = Pattern.compile("(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)(?:[eE][+-]?[0-9]+)?");
    private static final String[][] OPS = {
        {"||"}, {"&&"}, {"==","!=","<=",">=","<",">"}, {"+","-"}, {"*","/","%"}
    };
    private final String source;
    private int pos, tokens;
    private int tokenLimit;

    private Expression(String text) { source = text; }

    static Node compile(String text) {
        return compile(text,Limits.DEFAULT);
    }
    static Node compile(String text,Limits limits) {
        Expression parser = new Expression(text);
        parser.tokenLimit=limits.tokens;
        Node result = parser.parse(0);
        if (parser.pos != text.length()) throw parser.error("Unexpected input");
        return result;
    }

    private IllegalArgumentException error(String msg) {
        return new IllegalArgumentException(msg + " at column " + (pos+1));
    }

    private void spaces() {
        while (pos < source.length() && Character.isWhitespace(source.charAt(pos))) pos++;
    }

    private boolean take(String token) {
        spaces();
        if (!source.startsWith(token, pos)) return false;
        if (++tokens > tokenLimit) throw error("maxExpressionTokens="+tokenLimit+" exceeded");
        pos += token.length();
        return true;
    }

    private void need(String token) {
        if (!take(token)) throw error("Expected " + token);
    }

    private Node parse(int level) {
        if (level == OPS.length) return unary();
        Node left = parse(level+1);
        outer: while (true) {
            for (String op : OPS[level]) {
                if (take(op)) {
                    left = binary(op, left, parse(level+1));
                    continue outer;
                }
            }
            return left;
        }
    }

    private Node unary() {
        if (take("-")) {
            Node arg=unary();
            return arg instanceof Constant c ? new Constant(-c.value) : apply(a -> -a, arg);
        }
        if (take("+")) return unary();
        if (take("!")) return apply(a -> a == 0 ? 1 : 0, unary());
        Node base = atom();
        return take("^") ? binary("^", base, unary()) : base;
    }

    private Node atom() {
        if (take("(")) {
            Node n = parse(0);
            need(")");
            return n;
        }
        var match = NUMBER.matcher(source).region(pos, source.length());
        if (match.lookingAt()) {
            double v = Double.parseDouble(match.group());
            if (!Double.isFinite(v)) throw error("Non-finite literal");
            pos = match.end();
            return new Constant(v);
        }
        int start = pos;
        while (pos < source.length() && Character.isLetter(source.charAt(pos))) pos++;
        String name = source.substring(start, pos);
        return switch (name) {
            case "x" -> (x,y,z) -> x;
            case "y" -> (x,y,z) -> y;
            case "z" -> (x,y,z) -> z;
            case "pi" -> (x,y,z) -> Math.PI;
            case "r" -> (x,y,z) -> Math.sqrt(x*x+y*y+z*z);
            case "" -> throw error("Expected number or variable");
            default -> {
                need("(");
                if (Geometry.known(name)) {
                    var args=new java.util.ArrayList<Node>();
                    do { args.add(parse(0)); } while (take(","));
                    need(")");
                    yield Geometry.make(name,args);
                }
                Node a = parse(0);
                if (take(",")) {
                    Node b = parse(0);
                    need(")");
                    yield binary(name, a, b);
                }
                need(")");
                yield apply(switch (name) {
                    case "abs" -> Math::abs;
                    case "sin" -> Math::sin;
                    case "cos" -> Math::cos;
                    case "sqrt" -> Math::sqrt;
                    case "floor" -> Math::floor;
                    case "ceil" -> Math::ceil;
                    case "exp" -> Math::exp;
                    default -> throw error("Unknown function " + name);
                }, a);
            }
        };
    }

    private static double finite(double n) {
        if (!Double.isFinite(n)) throw new IllegalArgumentException("Non-finite result. Guard invalid domains with &&");
        return n;
    }

    private static Node apply(DoubleUnaryOperator op, Node a) {
        return (x,y,z) -> finite(op.applyAsDouble(a.at(x,y,z)));
    }

    private Node binary(String op, Node a, Node b) {
        if (op.equals("&&")) return (x,y,z) -> a.at(x,y,z)!=0 && b.at(x,y,z)!=0 ? 1 : 0;
        if (op.equals("||")) return (x,y,z) -> a.at(x,y,z)!=0 || b.at(x,y,z)!=0 ? 1 : 0;
        DoubleBinaryOperator fn = switch (op) {
            case "+" -> Double::sum;
            case "-" -> (u,v) -> u-v;
            case "*" -> (u,v) -> u*v;
            case "/" -> (u,v) -> u/v;
            case "%" -> (u,v) -> u%v;
            case "^" -> Math::pow;
            case "min" -> Math::min;
            case "max" -> Math::max;
            case "atan2" -> Math::atan2;
            case "<" -> (u,v) -> u<v ? 1 : 0;
            case ">" -> (u,v) -> u>v ? 1 : 0;
            case "<=" -> (u,v) -> u<=v ? 1 : 0;
            case ">=" -> (u,v) -> u>=v ? 1 : 0;
            case "==" -> (u,v) -> u==v ? 1 : 0;
            case "!=" -> (u,v) -> u!=v ? 1 : 0;
            default -> throw error("Unknown function " + op);
        };
        return (x,y,z) -> finite(fn.applyAsDouble(a.at(x,y,z), b.at(x,y,z)));
    }
}
