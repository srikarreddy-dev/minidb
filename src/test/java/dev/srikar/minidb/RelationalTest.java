package dev.srikar.minidb;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class RelationalTest {
    private static int passed;
    private interface Throwing {void run() throws Exception;}
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);passed++;}
    private static void fails(Class<? extends Throwable> type,Throwing task) throws Exception {
        try{task.run();}catch(Throwable e){if(!type.isInstance(e))throw new AssertionError("unexpected failure",e);passed++;return;}
        throw new AssertionError("expected "+type);
    }
    public static void main(String[] args) throws Exception {
        if(args.length==2 && args[0].equals("crash-child")){
            try(RelationalDb db=new RelationalDb(Path.of(args[1]),4);var s=db.session()){
                s.execute("CREATE TABLE t (id INT PRIMARY KEY, val TEXT)");
                s.execute("INSERT INTO t VALUES (1, 'committed')");
                s.execute("BEGIN");s.execute("INSERT INTO t VALUES (2, 'uncommitted')");
                Runtime.getRuntime().halt(23);
            }
            return;
        }
        Path dir=Files.createTempDirectory("minidb-test-");
        try{
            pages(dir.resolve("pages.db"));
            sql(dir.resolve("sql.db"));
            isolation(dir.resolve("isolation.db"));
            randomized(dir.resolve("random.db"));
            crash(dir.resolve("crash.db"));
        }finally{try(var paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("PASS: "+passed+" relational/page-store assertions");
    }
    static void pages(Path path) throws Exception {
        byte[] data=new byte[9000];new Random(5).nextBytes(data);
        long committed;
        try(PageStore store=new PageStore(path,4)){
            store.commit(new byte[]{1});store.commit(data);
            check(store.generation()==2,"generation");
            check(Arrays.equals(data,store.readLatest()),"read from disk");
            long hits=store.cacheHits();store.readLatest();check(store.cacheHits()>hits,"cache hit");
            fails(java.nio.channels.OverlappingFileLockException.class,()->{try(PageStore ignored=new PageStore(path,1)){}});
            committed=Files.size(path);
        }
        Files.write(path,new byte[200],StandardOpenOption.APPEND);
        var inspection=StorageInspection.inspect(path);
        check(inspection.frames()==2 && inspection.trailingBytes()==200,"read-only inspection");
        check(Files.size(path)==committed+200,"inspection does not truncate");
        var policy=new StorageInspection.Policy(1,"review",2,0,3,committed-1);
        var review=StorageInspection.review(path,policy);
        check(!review.passed()&&review.findings().equals(
                List.of("trailing_bytes","minimum_frames","committed_bytes")),"policy findings");
        check(StorageInspection.review(path,new StorageInspection.Policy(
                1,"review",3,200,2,committed)).passed(),"policy boundary");
        fails(IllegalArgumentException.class,()->new StorageInspection.Policy(2,"review",1,0,0,0));
        check(Files.size(path)==committed+200,"policy does not truncate");
        var evidence=StorageInspection.evidence(path,policy);
        check(evidence.equals(StorageInspection.evidence(path,policy)),"stable evidence");
        check(!evidence.sha256().equals(StorageInspection.evidence(path,
                new StorageInspection.Policy(1,"review",3,0,3,committed-1)).sha256()),"policy bound");
        check(Files.size(path)==committed+200,"evidence does not truncate");
        var buffer = new java.io.ByteArrayOutputStream();
        try (var out = new java.io.PrintStream(buffer)) {
            check(InspectCli.run(new String[]{path.toString(), "--require-clean"}, out, out)==3,
                    "unclean tail exit code");
            check(buffer.toString().contains("\"trailing_bytes\":200"),"JSON report");
            check(InspectCli.run(new String[]{path.toString()}, out, out)==0,"report-only exit");
            check(InspectCli.run(new String[]{path.toString()+".missing"}, out, out)==2,
                    "missing database exit");
        }
        check(Files.size(path)==committed+200,"CLI does not truncate");
        try(PageStore store=new PageStore(path,2)){
            check(store.generation()==2,"recovered generation");check(Arrays.equals(data,store.latest()),"recovered image");
            check(Files.size(path)==committed,"partial tail truncated");
            store.commit(new byte[]{2});
        }
        long last=Files.size(path);
        try(FileChannel c=FileChannel.open(path,StandardOpenOption.WRITE)){c.truncate(last-50);}
        try(PageStore store=new PageStore(path,2)){check(store.generation()==2,"incomplete data page ignored");}
        try(FileChannel c=FileChannel.open(path,StandardOpenOption.WRITE)){
            c.write(ByteBuffer.wrap(new byte[]{(byte)(data[0]^1)}),3L*PageStore.PAGE_SIZE);
        }
        fails(IOException.class,()->StorageInspection.inspect(path));
        fails(IOException.class,()->{try(PageStore ignored=new PageStore(path,1)){}});
    }
    static void sql(Path path)throws Exception{
        try(RelationalDb db=new RelationalDb(path,8);var s=db.session()){
            s.execute("CREATE TABLE inventory (id INT PRIMARY KEY, label TEXT, amount INT)");
            s.execute("INSERT INTO inventory VALUES (2, 'O''Brien', -3)");
            s.execute("INSERT INTO inventory VALUES (1, 'apple', 8);");
            check(s.execute("SELECT label FROM inventory WHERE id = 2").rows().equals(List.of(List.of("O'Brien"))),"quoted text");
            check(s.execute("SELECT * FROM inventory").rows().get(0).get(0).equals(1),"primary ordering");
            fails(IllegalArgumentException.class,()->s.execute("INSERT INTO inventory VALUES (1, 'duplicate', 0)"));
            fails(IllegalArgumentException.class,()->s.execute("INSERT INTO inventory VALUES (3, 9, 2)"));
            fails(IllegalArgumentException.class,()->s.execute("DELETE FROM inventory; SELECT * FROM inventory"));
            check(s.execute("EXPLAIN SELECT * FROM inventory WHERE label = 'apple'").plan().equals("TABLE_SCAN_FILTER"),"scan plan");
            s.execute("CREATE INDEX by_label ON inventory (label)");
            check(s.execute("EXPLAIN SELECT * FROM inventory WHERE label = 'apple'").plan().equals("SECONDARY_LOOKUP"),"index plan");
            s.execute("UPDATE inventory SET label = 'pear' WHERE id = 1");
            check(s.execute("SELECT * FROM inventory WHERE label = 'apple'").rows().isEmpty(),"old index removed");
            check(s.execute("SELECT * FROM inventory WHERE label = 'pear'").rows().size()==1,"new index present");
            s.execute("DELETE FROM inventory WHERE id = 2");
            check(s.execute("SELECT * FROM inventory").rows().size()==1,"delete");
        }
        try(RelationalDb db=new RelationalDb(path,4);var s=db.session()){
            check(s.execute("SELECT amount FROM inventory WHERE label = 'pear'").rows().equals(List.of(List.of(8))),"reopen typed row");
            check(s.execute("EXPLAIN SELECT * FROM inventory WHERE label = 'pear'").plan().equals("SECONDARY_LOOKUP"),"index rebuilt");
        }
    }
    static void isolation(Path path)throws Exception{
        try(RelationalDb db=new RelationalDb(path,4);var a=db.session();var b=db.session()){
            a.execute("CREATE TABLE t (id INT PRIMARY KEY, val TEXT)");
            long start=db.generation();
            a.execute("BEGIN");a.execute("INSERT INTO t VALUES (1, 'pending')");
            ExecutorService pool=Executors.newSingleThreadExecutor();
            try{
                check(pool.submit(()->b.execute("SELECT * FROM t").rows().isEmpty()).get(5,TimeUnit.SECONDS),"committed reader");
                check(a.execute("SELECT * FROM t").rows().size()==1,"read own writes");
                fails(IllegalStateException.class,()->b.execute("INSERT INTO t VALUES (2, 'blocked')"));
                fails(IllegalArgumentException.class,()->a.execute("INSERT INTO t VALUES (1, 'bad')"));
                check(a.execute("SELECT * FROM t").rows().size()==1,"statement atomic");
                a.execute("ROLLBACK");check(db.generation()==start,"rollback not persisted");
                a.execute("BEGIN");a.execute("INSERT INTO t VALUES (1, 'yes')");a.execute("INSERT INTO t VALUES (2, 'yes')");
                a.execute("COMMIT");check(db.generation()==start+1,"one durable frame");
                check(b.execute("SELECT * FROM t").rows().size()==2,"committed visible");
                try(var c=db.session()){c.execute("BEGIN");c.execute("DELETE FROM t");}
                check(b.execute("SELECT * FROM t").rows().size()==2,"session close rollback");
            }finally{pool.shutdownNow();}
        }
        try(RelationalDb db=new RelationalDb(path,2);var s=db.session()){check(s.execute("SELECT * FROM t").rows().size()==2,"durable batch");}
    }
    static void crash(Path path)throws Exception{
        String java=Path.of(System.getProperty("java.home"),"bin","java").toString();
        Process child=new ProcessBuilder(java,"-cp",System.getProperty("java.class.path"),
            RelationalTest.class.getName(),"crash-child",path.toString()).inheritIO().start();
        if(!child.waitFor(20,TimeUnit.SECONDS)){child.destroyForcibly();throw new AssertionError("child timeout");}
        check(child.exitValue()==23,"process halted without close");
        try(RelationalDb db=new RelationalDb(path,4);var s=db.session()){
            check(s.execute("SELECT * FROM t").rows().equals(List.of(List.of(1,"committed"))),"committed data survives halt; pending excluded");
        }
    }
    static void randomized(Path path)throws Exception{
        TreeMap<Integer,Integer> expected=new TreeMap<>();
        try(RelationalDb db=new RelationalDb(path,4);var s=db.session()){
            s.execute("CREATE TABLE t (id INT PRIMARY KEY, val INT)");s.execute("BEGIN");
            Random random=new Random(17);
            for(int i=0;i<250;i++){
                int k=random.nextInt(80),v=random.nextInt(100);
                if(expected.containsKey(k)){
                    if(i%3==0){s.execute("DELETE FROM t WHERE id = "+k);expected.remove(k);}
                    else{s.execute("UPDATE t SET val = "+v+" WHERE id = "+k);expected.put(k,v);}
                }else{s.execute("INSERT INTO t VALUES ("+k+", "+v+")");expected.put(k,v);}
            }
            s.execute("COMMIT");
            check(s.execute("SELECT * FROM t").rows().equals(expected.entrySet().stream().map(e->List.of((Object)e.getKey(),e.getValue())).toList()),"reference model");
        }
    }
}
