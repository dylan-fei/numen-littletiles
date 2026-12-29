package bridge;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** A job keeps one validated snapshot, including when the config is edited mid-build. */
final class Limits {
    static final Limits DEFAULT=new Limits(new Properties());
    final int axis,blocks,grid,rules,materials,chars,tokens,boxes,perCell,existing,parts,workers;
    final long samples,memory,modelBytes,importBytes;
    final long globalMemory,agentMemory;
    final int concurrentParts,commandWindow;
    final int cameraChunks,cameraMaxChunks;
    final Studio.Options options;

    static Limits read(Path path) throws IOException {
        Properties p=new Properties();
        if(Files.exists(path)) try(var reader=Files.newBufferedReader(path)) { p.load(reader); }
        return new Limits(p);
    }
    Limits(Properties p) {
        axis=value(p,"maxAxis",1024,1,1000000);
        blocks=value(p,"maxBlocks",65536,1,16777216);
        samples=number(p,"maxSamples",536870912L,1,1L<<42);
        grid=value(p,"maxGrid",64,1,64);
        rules=value(p,"maxRules",128,1,4096);
        materials=value(p,"maxMaterials",128,1,4096);
        chars=value(p,"maxRuleChars",16384,1,65535);
        tokens=value(p,"maxExpressionTokens",128,1,256);
        boxes=value(p,"maxBoxes",262144,1,16777216);
        perCell=value(p,"maxBoxesPerBlock",1024,1,262144);
        existing=value(p,"maxExistingBoxes",2048,1,262144);
        parts=value(p,"maxProjectParts",0,0,Integer.MAX_VALUE);
        workers=value(p,"maxWorkers",12,1,64);
        memory=Math.min((long)value(p,"maxPlanMiB",64,1,4096)<<20,Runtime.getRuntime().maxMemory()/16);
        globalMemory=Math.min((long)value(p,"globalMemoryMiB",1024,64,16384)<<20,Runtime.getRuntime().maxMemory()/2);
        agentMemory=Math.min(globalMemory,(long)value(p,"agentMemoryMiB",384,64,16384)<<20);
        concurrentParts=value(p,"maxConcurrentParts",3,1,16);
        commandWindow=value(p,"commandWindow",32,1,256);
        modelBytes=(long)value(p,"maxModelMiB",64,1,2048)<<20;
        importBytes=(long)value(p,"maxImportMiB",16,1,256)<<20;
        cameraMaxChunks=value(p,"cameraMaxChunks",16,1,32);
        cameraChunks=Math.min(cameraMaxChunks,value(p,"cameraChunks",6,1,32));
        options=Studio.Options.parse(p);
    }
    static int value(Properties p,String key,int def,int min,int max) {
        return (int)number(p,key,def,min,max);
    }
    static long number(Properties p,String key,long def,long min,long max) {
        try {
            long n=Long.parseLong(p.getProperty(key,Long.toString(def)).strip());
            if(n>=min && n<=max) return n;
        } catch(NumberFormatException ignored) {}
        throw new IllegalArgumentException(key+" must be an integer in "+min+".."+max);
    }
    int capacity(int g) {
        long edge=Math.min(axis,blocks);
        return (int)Math.min(Math.min(blocks,edge*edge*edge),Math.min(samples/g/g/g,memory/16));
    }
    List<Integer> grids(List<Integer> installed) {
        return installed.stream().filter(g->g>0 && g<=grid && Integer.bitCount(g)==1 && capacity(g)>0).toList();
    }
    // Stable values only. The live worker budget belongs to an explicit limits() query.
    static final String GRID_CAPS="可用网格→理论最大包围格数";
    Map<String,Object> settings(List<Integer> installed) {
        Map<Integer,Integer> effective=new LinkedHashMap<>();
        for(int g:grids(installed)) effective.put(g,capacity(g));
        var fields=new LinkedHashMap<String,Object>();
        fields.put("cameraChunks",cameraChunks);
        fields.put("cameraMaxChunks",cameraMaxChunks);
        fields.put("maxAxis",axis);
        fields.put("maxBlocks",blocks);
        fields.put("maxSamples",samples);
        fields.put("maxGrid",grid);
        fields.put(GRID_CAPS,Collections.unmodifiableMap(effective));
        fields.put("maxRules",rules);
        fields.put("maxMaterials",materials);
        fields.put("maxRuleChars",chars);
        fields.put("maxExpressionTokens",tokens);
        fields.put("maxBoxes",boxes);
        fields.put("maxBoxesPerBlock",Math.min(boxes,perCell));
        fields.put("maxExistingBoxes",existing);
        fields.put("maxWorkers",workers);
        fields.put("计划预算字节",memory);
        fields.put("maxModelMiB",modelBytes>>20);
        fields.put("maxImportMiB",importBytes>>20);
        fields.put("globalMemoryMiB",globalMemory>>20);
        fields.put("agentMemoryMiB",agentMemory>>20);
        fields.put("maxConcurrentParts",concurrentParts);
        fields.put("commandWindow",commandWindow);
        fields.put("maxProjectParts",parts==0?"不限制":parts);
        fields.put("writeMode",options.single()?"single":"batched");
        fields.put("singleMaxBlocks",options.singleLimit());
        fields.put("blocksPerTick",options.batch());
        fields.put("microsPerTick",options.micros());
        return Collections.unmodifiableMap(fields);
    }
    static String summary(Map<String,Object> fields) {
        var text=new StringJoiner(" ","单稿/分区 ","");
        for(String key:List.of("maxAxis","maxBlocks","maxSamples",GRID_CAPS,"maxRules",
                "maxBoxes","maxBoxesPerBlock","writeMode"))
            text.add(key+"="+fields.get(key));
        if("single".equals(fields.get("writeMode"))) text.add("singleMaxBlocks="+fields.get("singleMaxBlocks"));
        return text.toString();
    }
    static String changes(Map<String,Object> fields,Map<String,Object> previous) {
        var text=new StringJoiner(" ");
        fields.forEach((key,value)->{
            if(!value.equals(previous.get(key))) text.add(key+"="+value);
        });
        return text.toString();
    }
    String describe(List<Integer> installed) {
        return "每个草稿或分区 "+changes(settings(installed),Map.of())+" 当前线程预算="+Workers.parallelism()+
            "。实际还受几何复杂度、可用资源和游戏权限限制。优先 workspace.stage，超额时自动分区并返回 p- 编号。";
    }
    static class PartitionFull extends IllegalArgumentException {
        PartitionFull(String message) { super(message); }
    }
    static long cost(Plan.Cell c) { return c.full()?96L:2L*c.commandLength()+512+96L*c.boxes(); }
    void checkCounts(long count,long bytes) {
        if(count>boxes) throw new PartitionFull("maxBoxes="+boxes+" exceeded");
        if(bytes>memory) throw new PartitionFull("Plan budget exceeded: "+memory+" bytes");
    }
}
