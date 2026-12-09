package dev.srikar.minidb;

import java.nio.file.*;
import java.util.*;

/** Synthetic benchmark: in-memory B+ tree and full-image relational commits are separate workloads. */
public final class Benchmark {
    public static void main(String[] args)throws Exception{
        int n=args.length==0?1000:Integer.parseInt(args[0]);
        if(n<10||n>10000)throw new IllegalArgumentException("rows: 10..10000");
        BPlusTree tree=new BPlusTree(16);TreeMap<Integer,String> reference=new TreeMap<>();
        Random r=new Random(42);int[] keys=new int[n];
        for(int i=0;i<n;i++)keys[i]=r.nextInt(n*2);
        long start=System.nanoTime();for(int key:keys)tree.put(key,"v"+key);long insert=System.nanoTime()-start;
        for(int key:keys)reference.put(key,"v"+key);
        start=System.nanoTime();for(int key:keys)if(tree.get(key)==null)throw new AssertionError();long lookup=System.nanoTime()-start;
        if(!tree.range(Integer.MIN_VALUE,Integer.MAX_VALUE).equals(new ArrayList<>(reference.entrySet())))throw new AssertionError("B+ tree mismatch");
        Path file=Files.createTempFile("minidb-bench-",".db");long transaction,query,recovery,bytes;
        int rows=Math.min(n,1000);
        try{
            try(RelationalDb db=new RelationalDb(file,64);var s=db.session()){
                s.execute("CREATE TABLE t (id INT PRIMARY KEY, grp INT)");s.execute("BEGIN");
                start=System.nanoTime();
                for(int i=0;i<rows;i++)s.execute("INSERT INTO t VALUES ("+i+", "+(i%10)+")");
                s.execute("COMMIT");transaction=System.nanoTime()-start;
                s.execute("CREATE INDEX by_grp ON t (grp)");
                start=System.nanoTime();
                for(int i=0;i<100;i++)if(s.execute("SELECT * FROM t WHERE grp = 0").rows().size()!=(rows+9)/10)throw new AssertionError();
                query=System.nanoTime()-start;
            }
            bytes=Files.size(file);start=System.nanoTime();
            try(RelationalDb db=new RelationalDb(file,64);var s=db.session()){if(s.execute("SELECT * FROM t").rows().size()!=rows)throw new AssertionError();}
            recovery=System.nanoTime()-start;
        }finally{Files.deleteIfExists(file);}
        System.out.printf(Locale.ROOT,"{\"seed\":42,\"java\":\"%s\",\"os\":\"%s\",\"cpus\":%d,\"tree_operations\":%d,\"tree_unique_keys\":%d,\"tree_insert_ms\":%.3f,\"tree_lookup_ms\":%.3f,\"transaction_rows\":%d,\"transaction_ms\":%.3f,\"indexed_queries\":100,\"indexed_query_total_ms\":%.3f,\"reopen_ms\":%.3f,\"file_bytes\":%d,\"verified\":true}%n",
            System.getProperty("java.version"),System.getProperty("os.name"),Runtime.getRuntime().availableProcessors(),n,tree.size(),insert/1e6,lookup/1e6,rows,transaction/1e6,query/1e6,recovery/1e6,bytes);
    }
}
