package bridge;

import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;

/** One shared, bounded pool. Never fall back to running computations on the caller. */
final class Workers {
    private static final Runtime VM=Runtime.getRuntime();
    private static final int CPUS=VM.availableProcessors();
    private static final int MAX=Math.max(1,Math.min(64,CPUS-2));
    private static volatile int ceiling=Math.min(12,MAX);
    private static final AtomicInteger THREAD_ID=new AtomicInteger();
    private static final ThreadPoolExecutor POOL=new ThreadPoolExecutor(1,ceiling,15,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(256),task->{
            var thread=new Thread(task,"LT-geometry-"+THREAD_ID.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY-1);
            return thread;
        },new ThreadPoolExecutor.AbortPolicy());
    static { POOL.allowCoreThreadTimeOut(true); }
    private static long nextPoll;
    private static volatile double mspt;
    static void tickTime(double ms) { mspt=ms; }
    static int parallelism() { return POOL.getCorePoolSize(); }
    static synchronized void configure(int workers) {
        int requested=Math.min(workers,MAX);
        if(requested==ceiling) return;
        if(POOL.getCorePoolSize()>requested) POOL.setCorePoolSize(requested);
        POOL.setMaximumPoolSize(requested);
        ceiling=requested;
        nextPoll=0;
        adapt();
    }

    static int limit(int cpus,double cpu,double freeMiB,double tickMs) {
        int reserved=cpus>=6?2:1;
        int capacity=Math.min(64,Math.max(1,cpus-reserved));
        int available=(int)Math.floor(cpus*(1-Numbers.clamp(cpu,0,1)));
        int memory=(int)(freeMiB/32);
        int tick=tickMs>=48?1:tickMs>=40?Math.max(1,capacity/2):capacity;
        return Math.max(1,Math.min(Math.min(capacity,tick),Math.min(memory,available)));
    }

    static int pipelineWidth(Limits limits) {
        return mspt>=45 ? 1 : Math.min(limits.workers,Math.min(limits.concurrentParts,Math.max(1,parallelism())));
    }
    private static synchronized void adapt() {
        long now=System.nanoTime();
        if (now-nextPoll<0 && nextPoll!=0) return;
        nextPoll=now+500_000_000L;
        double cpu=0.5;
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            double load=os.getCpuLoad();
            if (load>=0) cpu=load;
        }
        long free=VM.maxMemory()-VM.totalMemory()+VM.freeMemory();
        int n=limit(CPUS,cpu,free/1048576.0,mspt);
        POOL.setCorePoolSize(Math.min(n,ceiling));
    }

    static <T> CompletableFuture<T> async(Supplier<T> fn) {
        try {
            return CompletableFuture.supplyAsync(()->{ adapt(); return fn.get(); },POOL);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(new IllegalStateException("Geometry queue full. Retry later."));
        }
    }

    static final class Batch {
        final AtomicInteger completed=new AtomicInteger();
        final AtomicBoolean cancelled=new AtomicBoolean();
        final CompletableFuture<Plan> future;
        final Plan.Spec spec,whole;
        final Limits limits;
        volatile boolean paused;
        volatile List<Plan.Rule> rules=List.of();
        private final AtomicInteger cursor=new AtomicInteger(), boxes=new AtomicInteger();
        private final AtomicLong bytes=new AtomicLong();
        private Plan.Cell[] results;
        private int stride;
        Batch(Plan.Spec spec) {
            this(spec,spec,Limits.DEFAULT);
        }
        Batch(Plan.Spec spec,Plan.Spec whole,Limits limits) {
            this(spec,whole,limits,null);
        }
        Batch(Plan.Spec spec,Plan.Spec whole,Limits limits,List<Plan.Rule> compiled) {
            this.spec=spec;
            this.whole=whole;
            this.limits=limits;
            // Every continuation doing geometry is scheduled explicitly, even for already completed futures.
            future=async(()->{
                rules=compiled==null?Plan.compile(spec,limits):compiled;
                results=new Plan.Cell[spec.volume()];
                int g=spec.grid();
                stride=Numbers.clamp(32768/(g*g*g),spec.volume()>8192?128:1,256);
                return true;
            }).thenComposeAsync(ok->{
                int lanes=Math.min(ceiling,(spec.volume()+stride-1)/stride);
                var work=new CompletableFuture<?>[lanes];
                for (int i=0;i<lanes;i++) work[i]=lane();
                return CompletableFuture.allOf(work);
            },POOL).thenApplyAsync(n->{
                if (cancelled.get()) throw new CancellationException();
                var cells=new ArrayList<Plan.Cell>();
                long voxels=0;
                for (var c:results) if(c!=null) { cells.add(c); voxels+=c.voxels(); }
                results=null;
                return new Plan(List.copyOf(cells),voxels,boxes.get());
            },POOL);
        }

        private CompletableFuture<Void> lane() {
            var result=new CompletableFuture<Void>();
            class Slice implements Runnable {
                void enqueue() {
                    try { POOL.execute(this); }
                    catch (RejectedExecutionException ex) { result.completeExceptionally(ex); }
                }
                public void run() {
                    try {
                        if (cancelled.get()) { result.complete(null); return; }
                        if (paused) {
                            CompletableFuture.delayedExecutor(100,TimeUnit.MILLISECONDS).execute(this::enqueue);
                            return;
                        }
                        adapt();
                        int first=cursor.getAndAdd(stride);
                        if (first>=spec.volume()) { result.complete(null); return; }
                        int end=Math.min(spec.volume(),first+stride);
                        long allocated=0;
                        int added=0;
                        for (int i=first;i<end;i++) {
                            if (cancelled.get()) { result.complete(null); return; }
                            var c=Plan.render(spec,whole,rules,i,cancelled::get,limits);
                            if (c!=null) {
                                added+=c.boxes(); allocated+=Limits.cost(c);
                                limits.checkCounts(added,allocated);
                                results[i]=c;
                            }
                        }
                        limits.checkCounts(boxes.addAndGet(added),bytes.addAndGet(allocated));
                        completed.addAndGet(end-first);
                        enqueue();
                    } catch (Throwable ex) {
                        if (ex instanceof CancellationException && cancelled.get()) result.complete(null);
                        else { cancelled.set(true); result.completeExceptionally(ex); }
                    }
                }
            }
            new Slice().enqueue();
            return result;
        }
        void cancel() { cancelled.set(true); }
    }
}
