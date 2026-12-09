package dev.srikar.minidb;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

public final class SqlCli {
    public static void main(String[] args) throws Exception {
        if(args.length!=1){System.err.println("Usage: minidb-sql <database-file>");System.exit(2);}
        boolean failed=false;
        try(RelationalDb db=new RelationalDb(Path.of(args[0]),64);
            var session=db.session();
            var reader=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8))){
            String line;
            while((line=reader.readLine())!=null){
                if(line.isBlank())continue;
                if(line.strip().equalsIgnoreCase("EXIT"))break;
                try{
                    var result=session.execute(line);
                    if(!result.columns().isEmpty()){
                        System.out.println(String.join(" | ",result.columns()));
                        for(var row:result.rows())System.out.println(String.join(" | ",row.stream().map(Object::toString).toList()));
                    }else System.out.println("OK ("+result.affected()+" affected)");
                }catch(IllegalArgumentException | IllegalStateException error){System.err.println("ERROR: "+error.getMessage());failed=true;}
            }
        }
        if(failed)System.exit(1);
    }
}
