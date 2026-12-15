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
        default boolean canClassify() { return false; }
        default boolean isSafe() { return false; }
    }
    record Constant(double value) implements Node {
        public double at(double x,double y,double z) { return value; }
        public int classify(double x,double y,double z,double size) { return value==0 ? -1 : 1; }
        public boolean canClassify() { return true; }
        public boolean isSafe() { return true; }
    }
    private record Axis(int index, boolean abs) implements Node {
        public double at(double x,double y,double z) {
            double v = index==0 ? x : index==1 ? y : z;
            return abs ? Math.abs(v) : v;
        }
        public boolean isSafe() { return true; }
        double min(double x,double y,double z,double size) {
            double lo = index==0 ? x : index==1 ? y : z, hi = lo+size;
            if (!abs) return lo;
            return (lo<=0 && hi>=0) ? 0 : Math.min(Math.abs(lo), Math.abs(hi));
        }
        double max(double x,double y,double z,double size) {
            double lo = index==0 ? x : index==1 ? y : z, hi = lo+size;
            return abs ? Math.max(Math.abs(lo), Math.abs(hi)) : hi;
        }
    }
    private static final Node RADIUS = new Node() {
        public double at(double x,double y,double z) { return Math.sqrt(x*x+y*y+z*z); }
        public boolean isSafe() { return true; }
    };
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
        if (take("!")) {
            Node arg=unary();
            if (arg instanceof Constant c) return new Constant(c.value == 0 ? 1 : 0);
            return new Node() {
                public double at(double x,double y,double z) { return arg.at(x,y,z) == 0 ? 1 : 0; }
                public int classify(double x,double y,double z,double s) { return -arg.classify(x,y,z,s); }
                public boolean canClassify() { return arg.canClassify(); }
                public boolean isSafe() { return arg.isSafe(); }
            };
        }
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
        while (pos < source.length() && Character.isLetterOrDigit(source.charAt(pos))) pos++;
        String name = source.substring(start, pos);
        return switch (name) {
            case "x" -> new Axis(0, false);
            case "y" -> new Axis(1, false);
            case "z" -> new Axis(2, false);
            case "pi" -> new Constant(Math.PI);
            case "r" -> RADIUS;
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
                if (name.equals("abs") && a instanceof Axis ax && !ax.abs) yield new Axis(ax.index, true);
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
        if (a instanceof Constant c) {
            double value=op.applyAsDouble(c.value);
            // Invalid arithmetic is an evaluation error only if this branch is reached.
            if (Double.isFinite(value)) return new Constant(value);
        }
        return (x,y,z) -> finite(op.applyAsDouble(a.at(x,y,z)));
    }

    private static Node axisCompare(Axis ax, String op, double c) {
        return new Node() {
            public double at(double x,double y,double z) {
                double u = ax.at(x,y,z);
                return switch (op) {
                    case "<" -> u < c ? 1 : 0;
                    case "<=" -> u <= c ? 1 : 0;
                    case ">" -> u > c ? 1 : 0;
                    default -> u >= c ? 1 : 0;
                };
            }
            public int classify(double x,double y,double z,double s) {
                double lo = ax.min(x,y,z,s), hi = ax.max(x,y,z,s);
                return switch (op) {
                    case "<" -> hi <= c ? 1 : lo >= c ? -1 : 0;
                    case "<=" -> hi <= c ? 1 : (ax.abs ? lo > c : lo >= c) ? -1 : 0;
                    case ">" -> (ax.abs ? lo > c : lo >= c) ? 1 : hi <= c ? -1 : 0;
                    default -> lo >= c ? 1 : hi <= c ? -1 : 0;
                };
            }
            public boolean canClassify() { return true; }
            public boolean isSafe() { return true; }
        };
    }

    private static Node radiusCompare(String op, double c) {
        boolean less = op.equals("<") || op.equals("<=");
        return new Node() {
            public double at(double x,double y,double z) {
                double u = Math.sqrt(x*x+y*y+z*z);
                return switch (op) {
                    case "<" -> u < c ? 1 : 0;
                    case "<=" -> u <= c ? 1 : 0;
                    case ">" -> u > c ? 1 : 0;
                    default -> u >= c ? 1 : 0;
                };
            }
            public int classify(double x,double y,double z,double s) {
                double h = s*0.5, cx = x+h, cy = y+h, cz = z+h;
                double d = Math.sqrt(cx*cx+cy*cy+cz*cz) - c, m = 0.867*s;
                if (d < -m) return less ? 1 : -1;
                if (d > m) return less ? -1 : 1;
                return 0;
            }
            public boolean canClassify() { return true; }
            public boolean isSafe() { return true; }
        };
    }

    private static String flip(String op) {
        return switch (op) {
            case "<" -> ">";
            case "<=" -> ">=";
            case ">" -> "<";
            case ">=" -> "<=";
            default -> op;
        };
    }

    private static Node truth(Node b) {
        if (b instanceof Constant cb) return new Constant(cb.value != 0 ? 1 : 0);
        return new Node() {
            public double at(double x,double y,double z) { return b.at(x,y,z) != 0 ? 1 : 0; }
            public int classify(double x,double y,double z,double s) { return b.classify(x,y,z,s); }
            public boolean canClassify() { return b.canClassify(); }
            public boolean isSafe() { return b.isSafe(); }
        };
    }

    private Node binary(String op, Node a, Node b) {
        if (op.equals("&&")) {
            if (a instanceof Constant ca) return ca.value == 0 ? new Constant(0) : truth(b);
            boolean can = a.canClassify() || b.canClassify();
            boolean safe = a.isSafe() && b.isSafe();
            boolean aSafe = a.isSafe();
            return new Node() {
                public double at(double x,double y,double z) { return a.at(x,y,z)!=0 && b.at(x,y,z)!=0 ? 1 : 0; }
                public int classify(double x,double y,double z,double s) {
                    int ca = a.classify(x,y,z,s);
                    if (ca < 0) return -1;
                    int cb = b.classify(x,y,z,s);
                    if (ca > 0) return cb;
                    return (cb < 0 && aSafe) ? -1 : 0;
                }
                public boolean canClassify() { return can; }
                public boolean isSafe() { return safe; }
            };
        }
        if (op.equals("||")) {
            if (a instanceof Constant ca) return ca.value != 0 ? new Constant(1) : truth(b);
            boolean can = a.canClassify() || b.canClassify();
            boolean safe = a.isSafe() && b.isSafe();
            boolean aSafe = a.isSafe();
            return new Node() {
                public double at(double x,double y,double z) { return a.at(x,y,z)!=0 || b.at(x,y,z)!=0 ? 1 : 0; }
                public int classify(double x,double y,double z,double s) {
                    int ca = a.classify(x,y,z,s);
                    if (ca > 0) return 1;
                    int cb = b.classify(x,y,z,s);
                    if (ca < 0) return cb;
                    return (cb > 0 && aSafe) ? 1 : 0;
                }
                public boolean canClassify() { return can; }
                public boolean isSafe() { return safe; }
            };
        }
        boolean cmp = switch (op) { case "<",">","<=",">=","==","!=" -> true; default -> false; };
        if (op.equals("<") || op.equals("<=") || op.equals(">") || op.equals(">=")) {
            if (a instanceof Axis ax && b instanceof Constant cb) return axisCompare(ax, op, cb.value);
            if (a instanceof Constant ca && b instanceof Axis ax) return axisCompare(ax, flip(op), ca.value);
            if (a == RADIUS && b instanceof Constant cb) return radiusCompare(op, cb.value);
            if (a instanceof Constant ca && b == RADIUS) return radiusCompare(flip(op), ca.value);
        }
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
        if (a instanceof Constant ca && b instanceof Constant cb) {
            double value=fn.applyAsDouble(ca.value, cb.value);
            if (Double.isFinite(value)) return new Constant(value);
        }
        if (cmp) return (x,y,z) -> fn.applyAsDouble(a.at(x,y,z), b.at(x,y,z));
        return (x,y,z) -> finite(fn.applyAsDouble(a.at(x,y,z), b.at(x,y,z)));
    }
}
