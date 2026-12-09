package dev.srikar.minidb;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small typed catalog. Primary indexes use Java TreeMap; secondary indexes are rebuilt on load. */
final class Catalog {
    enum Type { INT, TEXT }
    record Column(String name, Type type) {}
    static final int MAX_ROWS = 100_000, MAX_TABLES = 128, MAX_COLUMNS = 32, MAX_TEXT = 65536;
    static String name(String value) {
        if (!value.matches("[a-zA-Z_][a-zA-Z0-9_]{0,63}")) throw new IllegalArgumentException("invalid identifier");
        return value.toLowerCase(Locale.ROOT);
    }
    static final class Table {
        final List<Column> columns;
        final TreeMap<Integer,List<Object>> rows = new TreeMap<>();
        final Map<Integer,Map<Object,TreeSet<Integer>>> indexes = new TreeMap<>();
        Table(List<Column> columns) {
            if (columns.isEmpty() || columns.size() > MAX_COLUMNS || columns.get(0).type() != Type.INT)
                throw new IllegalArgumentException("first column must be INT primary key");
            Set<String> names = new HashSet<>();
            for (Column c : columns) if (!names.add(c.name())) throw new IllegalArgumentException("duplicate column");
            this.columns = List.copyOf(columns);
        }
        int column(String value) {
            for (int i=0;i<columns.size();i++) if (columns.get(i).name().equals(name(value))) return i;
            throw new IllegalArgumentException("unknown column " + value);
        }
        void validate(List<Object> values) {
            if (values.size()!=columns.size()) throw new IllegalArgumentException("wrong number of values");
            for(int i=0;i<values.size();i++) {
                Object v=values.get(i);
                if (columns.get(i).type()==Type.INT ? !(v instanceof Integer) : !(v instanceof String))
                    throw new IllegalArgumentException("wrong type for "+columns.get(i).name());
                if(v instanceof String s && s.getBytes(StandardCharsets.UTF_8).length>MAX_TEXT)
                    throw new IllegalArgumentException("text too large");
            }
        }
        void insert(List<Object> values) {
            validate(values);
            int id=(Integer)values.get(0);
            if(rows.containsKey(id)) throw new IllegalArgumentException("duplicate primary key");
            if(rows.size()>=MAX_ROWS) throw new IllegalArgumentException("row limit");
            List<Object> row=List.copyOf(values); rows.put(id,row); addIndex(id,row);
        }
        void addIndex(int id,List<Object> row) {
            indexes.forEach((col,index)->index.computeIfAbsent(row.get(col),k->new TreeSet<>()).add(id));
        }
        void removeIndex(int id,List<Object> row) {
            indexes.forEach((col,index)->{
                TreeSet<Integer> keys=index.get(row.get(col)); keys.remove(id);
                if(keys.isEmpty()) index.remove(row.get(col));
            });
        }
        void createIndex(int col) {
            if(col==0 || indexes.containsKey(col)) throw new IllegalArgumentException("index already exists");
            Map<Object,TreeSet<Integer>> index=new HashMap<>(); indexes.put(col,index);
            rows.forEach((id,row)->index.computeIfAbsent(row.get(col),k->new TreeSet<>()).add(id));
        }
        List<Integer> keys(Integer col,Object value) {
            if(col==null) return new ArrayList<>(rows.keySet());
            if(col==0) return value instanceof Integer id && rows.containsKey(id)?List.of(id):List.of();
            if(indexes.containsKey(col)) return new ArrayList<>(indexes.get(col).getOrDefault(value,new TreeSet<>()));
            List<Integer> result=new ArrayList<>();
            rows.forEach((id,row)->{if(Objects.equals(row.get(col),value))result.add(id);});
            return result;
        }
        void delete(int id) { List<Object> old=rows.remove(id); if(old!=null)removeIndex(id,old); }
        void update(List<Integer> keys,int col,Object value) {
            if(col==0)throw new IllegalArgumentException("primary key updates unsupported");
            if(columns.get(col).type()==Type.INT ? !(value instanceof Integer) : !(value instanceof String))
                throw new IllegalArgumentException("wrong update type");
            if(value instanceof String s && s.getBytes(StandardCharsets.UTF_8).length>MAX_TEXT)
                throw new IllegalArgumentException("text too large");
            for(int id:keys){List<Object> copy=new ArrayList<>(rows.get(id));copy.set(col,value);validate(copy);}
            for(int id:keys){List<Object> old=rows.get(id),copy=new ArrayList<>(old);copy.set(col,value);
                removeIndex(id,old);rows.put(id,List.copyOf(copy));addIndex(id,copy);}
        }
    }
    final Map<String,Table> tables=new TreeMap<>();
    Table table(String identifier) {
        Table t=tables.get(name(identifier));if(t==null)throw new IllegalArgumentException("unknown table");return t;
    }
    void create(String identifier,List<Column> columns) {
        String n=name(identifier);
        if(tables.containsKey(n)||tables.size()>=MAX_TABLES)throw new IllegalArgumentException("table exists or limit reached");
        tables.put(n,new Table(columns));
    }
    static void text(DataOutputStream out,String s) throws IOException {
        byte[] bytes=s.getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);
    }
    static String text(DataInputStream in) throws IOException {
        int len=in.readInt();if(len<0||len>MAX_TEXT)throw new IOException("invalid string length");
        byte[] bytes=in.readNBytes(len);if(bytes.length!=len)throw new EOFException();return new String(bytes,StandardCharsets.UTF_8);
    }
    static int count(DataInputStream in,int max) throws IOException {
        int n=in.readInt();if(n<0||n>max)throw new IOException("invalid image count");return n;
    }
    byte[] encode() throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(1);out.writeInt(tables.size());
            for(var entry:tables.entrySet()){
                text(out,entry.getKey());Table t=entry.getValue();out.writeInt(t.columns.size());
                for(Column c:t.columns){text(out,c.name());out.writeByte(c.type().ordinal());}
                out.writeInt(t.indexes.size());for(int col:t.indexes.keySet())out.writeInt(col);
                out.writeInt(t.rows.size());
                for(var row:t.rows.values())for(int i=0;i<row.size();i++){
                    if(t.columns.get(i).type()==Type.INT)out.writeInt((Integer)row.get(i));else text(out,(String)row.get(i));
                    if(bytes.size()>PageStore.MAX_IMAGE)throw new IOException("database image exceeds 16 MiB");
                }
            }
        }
        return bytes.toByteArray();
    }
    static Catalog decode(byte[] bytes) throws IOException {
        Catalog catalog=new Catalog();if(bytes.length==0)return catalog;
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes))){
            if(in.readInt()!=1)throw new IOException("unsupported catalog version");
            int tables=count(in,MAX_TABLES);
            for(int i=0;i<tables;i++){
                String n=text(in);int cols=count(in,MAX_COLUMNS);List<Column> columns=new ArrayList<>();
                for(int j=0;j<cols;j++){String col=text(in);int type=in.readUnsignedByte();if(type>1)throw new IOException("invalid type");columns.add(new Column(name(col),Type.values()[type]));}
                catalog.create(n,columns);Table t=catalog.table(n);
                int indexes=count(in,MAX_COLUMNS);for(int j=0;j<indexes;j++){int col=in.readInt();if(col<=0||col>=cols)throw new IOException("invalid index");t.createIndex(col);}
                int rows=count(in,MAX_ROWS);for(int j=0;j<rows;j++){List<Object> row=new ArrayList<>();
                    for(Column c:columns)row.add(c.type()==Type.INT?in.readInt():text(in));t.insert(row);}
            }
            if(in.read()!=-1)throw new IOException("trailing catalog bytes");
        }catch(IllegalArgumentException e){throw new IOException("invalid catalog",e);}
        return catalog;
    }
}
