package bridge;

import java.util.*;
import static bridge.NativePaths.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import team.creative.creativecore.common.util.math.base.Axis;
import team.creative.littletiles.common.placement.shape.config.InterpolationAxisThicknessConfig;
import team.creative.littletiles.common.placement.shape.type.LittleShapeCurveWall;
import team.creative.creativecore.common.util.math.base.Facing;
import team.creative.littletiles.client.tool.shaper.ShapePosition;
import team.creative.littletiles.client.tool.shaper.ShapeSelection;
import team.creative.littletiles.common.grid.LittleGrid;
import team.creative.littletiles.common.math.box.LittleBox;
import team.creative.littletiles.common.math.box.collection.LittleBoxesSimple;
import team.creative.littletiles.common.math.vec.LittleVec;
import team.creative.littletiles.common.placement.PlacementPosition;
import team.creative.littletiles.common.placement.shape.config.InterpolationThicknessConfig;
import team.creative.littletiles.common.placement.shape.type.LittleShapeCurve;
import team.creative.littletiles.common.placement.shape.type.LittleShapeCatenary;
import team.creative.littletiles.common.placement.shape.config.CatenaryConfig;
import team.creative.littletiles.common.placement.shape.type.LittleShapeCurve.ShapeInterpolation;

/** Adapt LittleTiles shape tools to world-independent, integer-grid draft generation. */
final class PathSampler {
    // Positions are local to a zero anchor. No world, player, click or key state is read.
    static final class Selection extends ShapeSelection {
        Selection(LittleGrid grid,List<ShapePosition> points) { super(null,grid,points,true); }
        @Override public LittleBox getOverallBox() { return overallBox.copy(); }
    }
    static Selection selection(Input a,int flatten) {
        var grid=LittleGrid.get(a.grid());
        List<ShapePosition> positions=new ArrayList<>(a.points().size()/3);
        for(int i=0;i<a.points().size();i+=3) {
            var point=new LittleVec(flatten==0?0:a.points().get(i),flatten==1?0:a.points().get(i+1),
                flatten==2?0:a.points().get(i+2));
            positions.add(new ShapePosition(new PlacementPosition(BlockPos.ZERO,grid,point,Facing.UP),null,null));
        }
        return new Selection(grid,positions);
    }

    // Invoke the native placement tool's build method directly. Its raw samples
    // may overlap. Raster handles the union without pairwise clipping.
    private static final class Curve extends LittleShapeCurve {
        LittleBoxesSimple sample(Selection selection,String mode,int thickness) {
            var cfg=new InterpolationThicknessConfig();
            cfg.interpolation=interpolation(mode);
            cfg.thickness=thickness;
            var output=new LittleBoxesSimple(selection.pos,selection.grid);
            super.build(output,selection,cfg);
            return output;
        }
    }

    private static final class Wall extends LittleShapeCurveWall {
        LittleBoxesSimple sample(Selection selection,Design.CurveWall a,Axis axis) {
            var cfg=new InterpolationAxisThicknessConfig();
            cfg.axis=axis;
            cfg.interpolation=interpolation(a.interpolation());
            cfg.thickness=a.thickness();
            var output=new LittleBoxesSimple(selection.pos,selection.grid);
            super.build(output,selection,cfg);
            return output;
        }
    }

    // On a physical dedicated server Forge strips ShapeSelection.getOverallBox.
    // Reuse the native 3D sampler in the 2D drawing plane, then extrude its samples.
    static Models.Design wall(Design.CurveWall a,Limits limits,BooleanSupplier stop,boolean dedicated) {
        Axis axis;
        try { axis=Axis.valueOf(a.axis().toUpperCase(Locale.ROOT)); }
        catch(IllegalArgumentException e) { throw new IllegalArgumentException("Wall axis must be x, y or z"); }
        int flat=axis.ordinal();
        validate(a,limits,flat,stop);
        LittleBoxesSimple raw;
        if(dedicated) {
            int min=Integer.MAX_VALUE,max=Integer.MIN_VALUE;
            for(int i=flat;i<a.points().size();i+=3) {
                min=Math.min(min,a.points().get(i));
                max=Math.max(max,a.points().get(i));
            }
            raw=new Curve().sample(selection(a,flat),a.interpolation(),1);
            for(var box:raw) {
                box.setMin(axis,min);
                box.setMax(axis,max+1);
                box.growCentered(a.thickness()-1);
            }
        } else raw=new Wall().sample(selection(a,-1),a,axis);
        return raster(a,limits,stop,raw);
    }

    private static final class Cable extends LittleShapeCatenary {
        LittleBoxesSimple sample(Selection selection,Design.Catenary a) {
            if(a.points().size()!=6) throw new IllegalArgumentException("Catenary requires exactly two XYZ triples");
            if(a.drop()<0||a.drop()>128) throw new IllegalArgumentException("Catenary drop must be 0..128 microcells");
            var cfg=new CatenaryConfig();
            cfg.drop=a.drop();
            cfg.thickness=a.thickness();
            try { cfg.mode=CatenaryConfig.Mode.valueOf(a.mode().toUpperCase(Locale.ROOT)); }
            catch(IllegalArgumentException e) { throw new IllegalArgumentException("Use between or beyond"); }
            var output=new LittleBoxesSimple(selection.pos,selection.grid);
            var p=a.points();
            if(p.get(0).equals(p.get(3)) && p.get(2).equals(p.get(5))) {
                // pre245's vertical fallback has zero X/Z extent at thickness 1.
                // Use the inclusive endpoint column and the tool's own thickness convention.
                var column=selection.getOverallBox();
                column.growCentered(cfg.thickness-1);
                output.add(column);
            } else {
                super.build(output,selection,cfg);
            }
            return output;
        }
    }

    static ShapeInterpolation interpolation(String mode) {
        try { return ShapeInterpolation.valueOf(mode.toUpperCase(Locale.ROOT)); }
        catch(IllegalArgumentException e) { throw new IllegalArgumentException("Use linear, cubic or hermite"); }
    }

    static Models.Design generate(Input a,Limits limits,BooleanSupplier stop) {
        if(a instanceof Design.CurveWall wall)
            return wall(wall,limits,stop,FMLEnvironment.dist==Dist.DEDICATED_SERVER);
        validate(a,limits,-1,stop);
        if(a instanceof Design.Catenary cable)
            return raster(a,limits,stop,new Cable().sample(selection(a,-1),cable));
        var curve=(Design.Curve)a;
        var raw=new Curve().sample(selection(a,-1),curve.interpolation(),a.thickness());
        return raster(a,limits,stop,raw);
    }

}
