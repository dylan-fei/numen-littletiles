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
    private static final int MAX=Math.max(1,Math.min(12,CPUS-2));
    private static final ThreadPoolExecutor POOL=new ThreadPoolExecutor(1,MAX,15,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(256),Thread.ofPlatform().daemon().priority(Thread.NORM_PRIORITY-1)
        .name("LT-geometry-",1).factory(),new ThreadPoolExecutor.AbortPolicy());
    static { POOL.allowCoreThreadTimeOut(true); }
    private static long nextPoll;
    private static volatile double mspt;
    static void tickTime(double ms) { mspt=ms; }
    static int parallelism() { return POOL.getCorePoolSize(); }

    static int limit(int cpus,double cpu,double freeMiB,double tickMs) {
        int reserved=cpus>=6?2:1;
        int capacity=Math.min(12,Math.max(1,cpus-reserved));
        int available=(int)Math.floor(cpus*(1-Math.clamp(cpu,0,1)));
        int memory=(int)(freeMiB/32);
        int tick=tickMs>=48?1:tickMs>=40?Math.max(1,capacity/2):capacity;
        return Math.max(1,Math.min(Math.min(capacity,tick),Math.min(memory,available)));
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
        POOL.setCorePoolSize(Math.min(n,MAX));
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
        final Plan.Spec spec;
        volatile boolean paused;
        volatile List<Plan.Rule> rules=List.of();
        private final AtomicInteger cursor=new AtomicInteger(), boxes=new AtomicInteger();
        private final AtomicLong bytes=new AtomicLong();
        private Plan.Cell[] results;
        private int stride;
        Batch(Plan.Spec spec) {
            this.spec=spec;
            // Every continuation doing geometry is scheduled explicitly, even for already completed futures.
            future=async(()->{
                rules=Plan.compile(spec);
                results=new Plan.Cell[spec.volume()];
                int g=spec.grid();
                stride=Math.clamp(32768/(g*g*g),1,64);
                return true;
            }).thenComposeAsync(ok->{
                int lanes=Math.min(MAX,(spec.volume()+stride-1)/stride);
                var work=new CompletableFuture<?>[lanes];
                for (int i=0;i<lanes;i++) work[i]=lane();
                return CompletableFuture.allOf(work);
            },POOL).thenApplyAsync(n->{
                if (cancelled.get()) throw new CancellationException();
                var cells=new ArrayList<Plan.Cell>();
                int voxels=0;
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
                        for (int i=first;i<Math.min(spec.volume(),first+stride);i++) {
                            if (cancelled.get()) { result.complete(null); return; }
                            var c=Plan.render(spec,rules,i,cancelled::get);
                            if (c!=null) {
                                if (boxes.addAndGet(c.boxes())>262144 ||
                                    bytes.addAndGet(2L*c.command().length()+512+96L*c.boxes())>Math.min(64L<<20,VM.maxMemory()/16))
                                    throw new IllegalArgumentException("Plan memory budget exceeded. Split the design.");
                                results[i]=c;
                            }
                            completed.incrementAndGet();
                        }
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
