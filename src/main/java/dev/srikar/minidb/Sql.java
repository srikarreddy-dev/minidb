package dev.srikar.minidb;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deliberately small SQL grammar. Parse the complete statement before execution. */
final class Sql {
    enum Kind { READ, WRITE, BEGIN, COMMIT, ROLLBACK }
    interface Action { Result run(Catalog catalog); }
    record Result(List<String> columns, List<List<Object>> rows, int affected, String plan) {
        static Result changed(int count) { return new Result(List.of(), List.of(), count, ""); }
    }
    record Statement(Kind kind, Action action) {}
    record Filter(String column, Object value) {}
    private static final Pattern TOKEN = Pattern.compile("\\s+|[A-Za-z_][A-Za-z0-9_]*|-?[0-9]+|'(?:[^']|'')*'|[(),=*;]");
    private final List<String> tokens = new ArrayList<>();
    private int pos;
    private Sql(String input) {
        if(input == null || input.length() > 131072) throw new IllegalArgumentException("SQL length limit");
        Matcher matcher=TOKEN.matcher(input);
        int offset=0;
        while(offset<input.length()){
            matcher.region(offset,input.length());
            if(!matcher.lookingAt())throw new IllegalArgumentException("invalid SQL token at "+offset);
            String token=matcher.group();offset=matcher.end();
            if(!token.isBlank())tokens.add(token);
            if(tokens.size()>4096)throw new IllegalArgumentException("SQL token limit");
        }
    }
    static Statement parse(String input){return new Sql(input).statement();}
    private String take(){if(pos>=tokens.size())throw new IllegalArgumentException("unexpected end of SQL");return tokens.get(pos++);}
    private boolean accept(String value){if(pos<tokens.size()&&tokens.get(pos).equalsIgnoreCase(value)){pos++;return true;}return false;}
    private void expect(String value){if(!accept(value))throw new IllegalArgumentException("expected "+value);}
    private String ident(){return Catalog.name(take());}
    private Object literal(){
        String token=take();
        if(token.startsWith("'"))return token.substring(1,token.length()-1).replace("''","'");
        try{return Integer.valueOf(token);}catch(NumberFormatException e){throw new IllegalArgumentException("expected INT or quoted TEXT",e);}
    }
    private Filter filter(){if(!accept("WHERE"))return null;String column=ident();expect("=");return new Filter(column,literal());}
    private void end(){accept(";");if(pos!=tokens.size())throw new IllegalArgumentException("unexpected trailing SQL");}
    private Statement statement(){
        Statement result;
        if(accept("BEGIN"))result=new Statement(Kind.BEGIN,null);
        else if(accept("COMMIT"))result=new Statement(Kind.COMMIT,null);
        else if(accept("ROLLBACK"))result=new Statement(Kind.ROLLBACK,null);
        else if(accept("CREATE")){
            if(accept("TABLE")){
                String table=ident();expect("(");List<Catalog.Column> columns=new ArrayList<>();
                do{
                    String column=ident();
                    Catalog.Type type;
                    if(accept("INT")||accept("INTEGER"))type=Catalog.Type.INT;
                    else if(accept("TEXT"))type=Catalog.Type.TEXT;
                    else throw new IllegalArgumentException("expected INT or TEXT");
                    if(columns.isEmpty()){expect("PRIMARY");expect("KEY");}
                    columns.add(new Catalog.Column(column,type));
                }while(accept(","));
                expect(")");result=new Statement(Kind.WRITE,c->{c.create(table,columns);return Result.changed(0);});
            }else{
                expect("INDEX");ident();expect("ON");String table=ident();expect("(");String column=ident();expect(")");
                result=new Statement(Kind.WRITE,c->{Catalog.Table t=c.table(table);t.createIndex(t.column(column));return Result.changed(0);});
            }
        }else if(accept("INSERT")){
            expect("INTO");String table=ident();expect("VALUES");expect("(");List<Object> values=new ArrayList<>();
            do{values.add(literal());}while(accept(","));expect(")");
            result=new Statement(Kind.WRITE,c->{c.table(table).insert(values);return Result.changed(1);});
        }else if(accept("UPDATE")){
            String table=ident();expect("SET");String column=ident();expect("=");Object value=literal();Filter filter=filter();
            result=new Statement(Kind.WRITE,c->{Catalog.Table t=c.table(table);List<Integer> keys=keys(t,filter);t.update(keys,t.column(column),value);return Result.changed(keys.size());});
        }else if(accept("DELETE")){
            expect("FROM");String table=ident();Filter filter=filter();
            result=new Statement(Kind.WRITE,c->{Catalog.Table t=c.table(table);List<Integer> keys=keys(t,filter);keys.forEach(t::delete);return Result.changed(keys.size());});
        }else{
            boolean explain=accept("EXPLAIN");expect("SELECT");
            List<String> projection=new ArrayList<>();boolean all=accept("*");
            if(!all){do{projection.add(ident());}while(accept(","));}
            expect("FROM");String table=ident();Filter filter=filter();
            result=new Statement(Kind.READ,c->{
                Catalog.Table t=c.table(table);List<Integer> cols=new ArrayList<>();
                if(all){for(int i=0;i<t.columns.size();i++)cols.add(i);}
                else for(String column:projection)cols.add(t.column(column));
                Integer col=filter==null?null:t.column(filter.column());
                validateFilter(t,col,filter);
                String plan=col==null?"TABLE_SCAN":col==0?"PRIMARY_LOOKUP":t.indexes.containsKey(col)?"SECONDARY_LOOKUP":"TABLE_SCAN_FILTER";
                if(explain)return new Result(List.of("plan"),List.of(List.of(plan)),0,plan);
                List<List<Object>> rows=new ArrayList<>();
                for(int id:keys(t,filter)){List<Object> row=t.rows.get(id);rows.add(cols.stream().map(row::get).toList());}
                return new Result(cols.stream().map(i->t.columns.get(i).name()).toList(),List.copyOf(rows),0,plan);
            });
        }
        end();return result;
    }
    private static void validateFilter(Catalog.Table t,Integer col,Filter filter){
        if(col==null)return;
        if(t.columns.get(col).type()==Catalog.Type.INT?!(filter.value() instanceof Integer):!(filter.value() instanceof String))
            throw new IllegalArgumentException("WHERE type mismatch");
    }
    private static List<Integer> keys(Catalog.Table t,Filter filter){
        if(filter==null)return t.keys(null,null);
        int col=t.column(filter.column());validateFilter(t,col,filter);return t.keys(col,filter.value());
    }
}
