package com.jjx.engineering.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;

/** 无服务启动的离线入口；默认只读预演，生成的清空/重建SQL必须经db-migrate.sh执行。 */
public class DieRegisterImportCommand {
    public static void main(String[] args) throws Exception {
        List<String> a=Arrays.asList(args);
        if(a.contains("--help")||!a.contains("--file")) {
            System.out.println("存放登记表导入：--file <xlsx> [--emit-sql <439_x.sql> --expected-old-count 12134]\n默认只读解析；--emit-sql只写迁移文件，不连接/修改数据库。\n执行前置：迁移437/438、清旧授权；经db-migrate.sh核对usage/附件/引用/关联/维护为0后置空predecessor并DELETE，事务导入。\n不备份、不启停服务。网页新入口保留独立标准模板导入。");return;
        }
        Path file=Path.of(a.get(a.indexOf("--file")+1));
        var planner=new DieRegisterPlanner();DieRegisterPlanner.Plan plan;
        try(var in=Files.newInputStream(file)) {plan=planner.read(in);}
        if(a.contains("--emit-sql")) {
            if(!a.contains("--expected-old-count"))throw new IllegalArgumentException("必须指定授权前置刀模数");
            int count=Integer.parseInt(a.get(a.indexOf("--expected-old-count")+1));
            String hash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
            Path target=Path.of(a.get(a.indexOf("--emit-sql")+1));
            Files.writeString(target,new DieRegisterMigrationWriter().sql(plan,hash,count),StandardOpenOption.CREATE_NEW);
        }
        System.out.println(new ObjectMapper().findAndRegisterModules().writerWithDefaultPrettyPrinter().writeValueAsString(plan.summary()));
    }
}
