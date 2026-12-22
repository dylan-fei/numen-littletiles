package bridge;

import java.util.*;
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
final class NativePaths {
    interface Input {
        int x(); int y(); int z(); int grid(); String material(); List<Integer> points(); int thickness();
    }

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

    static void validate(Input a,Limits limits,int flatten,BooleanSupplier stop) {
        int g=a.grid();
        if(g<1||g>limits.grid||Integer.bitCount(g)!=1||limits.capacity(g)==0)
            throw new IllegalArgumentException("Grid unavailable. Check formula.grids()");
        if(a.thickness()<1||a.thickness()>g) throw new IllegalArgumentException("Thickness must be 1..grid microcells");
        var p=a.points();
        if(p.size()<6||p.size()%3!=0) throw new IllegalArgumentException("Supply at least two XYZ triples of integer microcell offsets");
        if(p.size()>limits.chars/2 || a.toString().length()>limits.chars)
            throw new IllegalArgumentException("Control points exceed maxRuleChars="+limits.chars);
        String mat=material(a);
        if(mat.length()>192||!Plan.BLOCK_ID.matcher(mat).matches()) throw new IllegalArgumentException("Invalid block ID");
        int[] lo={Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE};
        int[] hi={Integer.MIN_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE};
        long travel=0;
        for(int i=0;i<p.size();i+=3) {
            if(stop.getAsBoolean()) throw new CancellationException();
            long step=0;
            for(int k=0;k<3;k++) {
                int coord=p.get(i+k);
                if(Math.abs((long)coord)>(long)limits.axis*g) throw new IllegalArgumentException("Point too far from the anchor");
                lo[k]=Math.min(lo[k],coord); hi[k]=Math.max(hi[k],coord);
                if(i!=0&&k!=flatten) step+=Math.abs((long)coord-p.get(i-3+k));
            }
            if(i>0 && step==0) throw new IllegalArgumentException("Consecutive path points must differ in the drawing plane");
            travel+=step;
        }
        // Conservative allocation allowance before entering an upstream sampler.
        if(travel>limits.memory/768) throw new IllegalArgumentException("Path too long for the plan memory budget");
        bounds(a,g,lo,hi).check(limits);
    }
    static String material(Input a) {
        String id=a.material().contains(":")?a.material():"minecraft:"+a.material();
        return id.contains("#")?Tint.key(id,Tint.color(id)):id;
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

    // Inclusive microcell bounds. Floor division keeps negative offsets on the correct side.
    private static Plan.Spec bounds(Input a,int g,int[] lo,int[] hi) {
        int x=Math.floorDiv(lo[0],g),y=Math.floorDiv(lo[1],g),z=Math.floorDiv(lo[2],g);
        return new Plan.Spec(Math.addExact(a.x(),x),Math.addExact(a.y(),y),Math.addExact(a.z(),z),
            Math.floorDiv(hi[0],g)-x+1,Math.floorDiv(hi[1],g)-y+1,Math.floorDiv(hi[2],g)-z+1,g,a.toString());
    }

    static Models.Design raster(Input a,Limits limits,BooleanSupplier stop,LittleBoxesSimple raw) {
        if(stop.getAsBoolean()) throw new CancellationException();
        if(raw.isEmpty()) throw new IllegalArgumentException("Native sampler produced no boxes");
        var shape=raw.getSurroundingBox();
        int g=a.grid(),volume=g*g*g;
        var spec=bounds(a,g,new int[]{shape.minX,shape.minY,shape.minZ},
            new int[]{shape.maxX-1,shape.maxY-1,shape.maxZ-1});
        spec.check(limits);
        int ox=spec.ox()-a.x(),oy=spec.oy()-a.y(),oz=spec.oz()-a.z();
        var fields=new TreeMap<Integer,BitSet>();
        long bytes=64L*raw.size();
        long visits=0;
        for(var b:raw) {
            if(stop.getAsBoolean()) throw new CancellationException();
            for(int y=Math.floorDiv(b.minY,g);y<=Math.floorDiv(b.maxY-1,g);y++)
                for(int z=Math.floorDiv(b.minZ,g);z<=Math.floorDiv(b.maxZ-1,g);z++)
                    for(int x=Math.floorDiv(b.minX,g);x<=Math.floorDiv(b.maxX-1,g);x++) {
                        if((++visits&1023)==0 && stop.getAsBoolean()) throw new CancellationException();
                        if(visits>limits.memory/8) throw new IllegalArgumentException("Path exceeds raster budget");
                        int index=(((y-oy)*spec.sz())+(z-oz))*spec.sx()+x-ox;
                        BitSet field=fields.get(index);
                        if(field==null) {
                            bytes+=160+(volume+7)/8;
                            if(bytes>limits.memory || fields.size()>=limits.boxes) throw new Limits.PartitionFull("Native path exceeds plan budget");
                            field=new BitSet(volume);
                            fields.put(index,field);
                        }
                        int start=Math.max(0,b.minX-x*g),end=Math.min(g,b.maxX-x*g);
                        for(int j=Math.max(0,b.minY-y*g);j<Math.min(g,b.maxY-y*g);j++)
                            for(int k=Math.max(0,b.minZ-z*g);k<Math.min(g,b.maxZ-z*g);k++)
                                field.set((j*g+k)*g+start,(j*g+k)*g+end);
                    }
        }
        String[] palette={null,material(a)};
        var cells=new ArrayList<Plan.Cell>(fields.size());
        int boxes=0;
        long voxels=0;
        while(!fields.isEmpty()) {
            if(stop.getAsBoolean()) throw new CancellationException();
            var entry=fields.pollFirstEntry();
            int i=entry.getKey();
            var bits=entry.getValue();
            int x=spec.ox()+i%spec.sx(),y=spec.oy()+i/spec.sx()/spec.sz(),z=spec.oz()+i/spec.sx()%spec.sz();
            Plan.Cell cell;
            if(bits.cardinality()==volume) cell=Plan.solid(x,y,z,g,palette[1]);
            else {
                var field=Plan.scratch(volume);
                for(int j=bits.nextSetBit(0);j>=0;j=bits.nextSetBit(j+1)) field[j]=1;
                cell=Plan.cell(x,y,z,g,Plan.merge(field,palette,g,limits));
            }
            if(cell==null) throw new IllegalArgumentException("Invalid native geometry");
            bytes-=160+(volume+7)/8;
            limits.checkCounts(boxes+=cell.boxes(),bytes+=Limits.cost(cell));
            voxels+=cell.voxels();
            cells.add(cell);
        }
        return new Models.Design(spec,new Plan(List.copyOf(cells),voxels,boxes));
    }
}
