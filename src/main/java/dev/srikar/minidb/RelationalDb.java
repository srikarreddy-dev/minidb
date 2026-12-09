package dev.srikar.minidb;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Serialized sessions: one explicit writer, other sessions read the last committed image. */
public final class RelationalDb implements AutoCloseable {
    public record Result(List<String> columns,List<List<Object>> rows,int affected,String plan) {}
    private final PageStore store;
    private Catalog committed;
    private Session writer;
    private boolean closed,failed;
    public RelationalDb(Path path,int cachePages) throws IOException {
        store=new PageStore(path,cachePages);
        try {committed=Catalog.decode(store.latest());}
        catch(IOException | RuntimeException error){try{store.close();}catch(IOException closeError){error.addSuppressed(closeError);}throw error;}
    }
    public synchronized Session session(){ensureOpen();return new Session();}
    private void ensureOpen(){if(closed||failed)throw new IllegalStateException("database unavailable; reopen after I/O failure");}
    private Catalog copy(Catalog source) throws IOException {return Catalog.decode(source.encode());}
    private void persist(Catalog next) throws IOException {
        byte[] bytes=next.encode();
        try{store.commit(bytes);}catch(IOException e){failed=true;throw e;}
        committed=next;
    }
    public synchronized long generation(){ensureOpen();return store.generation();}
    public final class Session implements AutoCloseable {
        private Catalog pending;
        private boolean ended;
        private Session(){}
        public Result execute(String sql) throws IOException {
            synchronized(RelationalDb.this){
                ensureOpen();if(ended)throw new IllegalStateException("session closed");
                Sql.Statement statement=Sql.parse(sql);
                Sql.Result result;
                switch(statement.kind()){
                    case BEGIN -> {
                        if(writer!=null)throw new IllegalStateException("writer busy");
                        pending=copy(committed);writer=this;result=Sql.Result.changed(0);
                    }
                    case ROLLBACK -> {requireTransaction();pending=null;writer=null;result=Sql.Result.changed(0);}
                    case COMMIT -> {requireTransaction();persist(pending);pending=null;writer=null;result=Sql.Result.changed(0);}
                    case READ -> result=statement.action().run(pending==null?committed:pending);
                    case WRITE -> {
                        if(writer!=null&&writer!=this)throw new IllegalStateException("writer busy");
                        Catalog next=copy(pending==null?committed:pending);
                        result=statement.action().run(next);
                        if(pending==null)persist(next);else pending=next;
                    }
                    default -> throw new IllegalStateException("unknown statement");
                }
                return new Result(result.columns(),result.rows(),result.affected(),result.plan());
            }
        }
        private void requireTransaction(){if(writer!=this||pending==null)throw new IllegalStateException("no transaction");}
        @Override public void close(){synchronized(RelationalDb.this){if(writer==this)writer=null;pending=null;ended=true;}}
    }
    @Override public synchronized void close() throws IOException {
        if(closed)return;closed=true;if(writer!=null){writer.pending=null;writer=null;}store.close();
    }
}
