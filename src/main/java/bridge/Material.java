package bridge;

import com.dwinovo.numen.api.sdk.*;

public final class Material {
    public record Search(String filter,int page) implements Model.Op {}
    public record Match(String color,String filter,int page) implements Model.Op {}
    public record Detail(String material) implements Model.Op {}
    public record Sample(String material) implements Model.Op {}

    @Fn("Up to five block IDs in details. Filter by name or words such as wood, glass, light, rough. Page starts at 1.")
    public static Job<Bridge.Report> search(ServerCall c,Search a){return Model.run(c,a);}
    @Fn("Five #rrggbb matches after tint. Empty filter allows all. Pages start at 1.")
    public static Job<Bridge.Report> match(ServerCall c,Match a){return Model.run(c,a);}
    @Fn("One ID or ID#rrggbb. Report source, average RGB, alpha, texture contrast, light and tags.")
    public static Job<Bridge.Report> detail(ServerCall c,Detail a){return Model.run(c,a);}
    @Fn("Write a six-face sample PNG only on request. Source and path in details.")
    public static Job<Bridge.Report> sample(ServerCall c,Sample a){return Model.run(c,a);}
}
