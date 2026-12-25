package com.example.cfstag;

import java.util.*;

/** Pure Java bed-mesh selection, parsing and projection helpers. */
public final class BedMeshLogic {
    private BedMeshLogic() {}

    public static final class Result {
        public final double[][] matrix;
        public final String profile;
        /** active / saved / cache */
        public final String source;
        Result(double[][] matrix, String profile, String source) {
            this.matrix = matrix; this.profile = profile; this.source = source;
        }
    }

    /** Selects active matrices, saved profiles, configfile sections, then cached last valid data. */
    public static Result parse(Object meshValue, Object configValue, double[][] cached) {
        Map<?, ?> mesh = asMap(meshValue);
        if (mesh != null) {
            String profileName = text(mesh.get("profile_name"));
            double[][] m = matrix(mesh.get("probed_matrix"));
            if (valid(m)) return new Result(m, profileName.isEmpty() ? "Aktiv" : profileName, "active");
            m = matrix(mesh.get("mesh_matrix"));
            if (valid(m)) return new Result(m, profileName.isEmpty() ? "Aktiv" : profileName, "active");
            Map<?, ?> profiles = asMap(mesh.get("profiles"));
            if (profiles != null) {
                if (!profileName.isEmpty()) {
                    Map<?, ?> p = asMap(profiles.get(profileName));
                    m = matrix(p == null ? null : p.get("points"));
                    if (valid(m)) return new Result(m, profileName, "saved");
                }
                for (Map.Entry<?, ?> e : profiles.entrySet()) {
                    Map<?, ?> p = asMap(e.getValue());
                    m = matrix(p == null ? null : p.get("points"));
                    if (valid(m)) return new Result(m, text(e.getKey()), "saved");
                }
            }
        }
        Object cf = configValue;
        Map<?, ?> cfmap = asMap(cf);
        if (cfmap != null && cfmap.containsKey("result")) {
            Map<?, ?> result = asMap(cfmap.get("result"));
            Map<?, ?> status = result == null ? null : asMap(result.get("status"));
            cf = status != null && status.containsKey("configfile") ? status.get("configfile") : cf;
        }
        Map<?, ?> config = asMap(cf);
        if (config != null) {
            for (String rootName : Arrays.asList("settings", "config")) {
                Object root = config.containsKey(rootName) ? config.get(rootName) : config;
                Map<?, ?> sections = asMap(root);
                if (sections == null) continue;
                for (Map.Entry<?, ?> e : sections.entrySet()) {
                    String name = text(e.getKey()).trim();
                    if (!(name.equals("bed_mesh") || name.startsWith("bed_mesh "))) continue;
                    Map<?, ?> section = asMap(e.getValue());
                    if (section == null) continue;
                    double[][] m = matrix(section.get("points"));
                    if (valid(m)) return new Result(m, name.equals("bed_mesh") ? "Konfiguration" : name.substring("bed_mesh ".length()), "saved");
                }
            }
        }
        if (valid(cached)) return new Result(copy(cached), "Zuletzt gelesen", "cache");
        return null;
    }

    private static Map<?, ?> asMap(Object value) { return value instanceof Map ? (Map<?, ?>) value : null; }
    private static String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

    /** Accepts nested lists/arrays or Klipper config's multiline row strings. */
    public static double[][] matrix(Object raw) {
        if (raw instanceof String) {
            List<List<Double>> rows = new ArrayList<>();
            for (String line : ((String) raw).split("[\\r\\n]+")) {
                String s = line.trim(); if (s.isEmpty()) continue;
                String[] tokens = s.replaceAll("^[\\[\\(]|[\\]\\),]$", "").trim().split("[,\\s]+" );
                List<Double> row = new ArrayList<>();
                try { for (String token : tokens) if (!token.isEmpty()) row.add(Double.parseDouble(token)); }
                catch (RuntimeException ex) { return null; }
                if (!row.isEmpty()) rows.add(row);
            }
            return fromRows(rows);
        }
        if (raw instanceof List) {
            List<?> source = (List<?>) raw; List<List<Double>> rows = new ArrayList<>();
            for (Object item : source) {
                if (item instanceof List) {
                    List<Double> row = new ArrayList<>();
                    for (Object v : (List<?>) item) { Double n = number(v); if (n == null) return null; row.add(n); }
                    rows.add(row);
                } else if (item instanceof String) {
                    double[][] one = matrix(item); if (one == null || one.length != 1) return null;
                    List<Double> row = new ArrayList<>(); for (double n : one[0]) row.add(n); rows.add(row);
                } else return null;
            }
            return fromRows(rows);
        }
        if (raw != null && raw.getClass().isArray()) {
            int n = java.lang.reflect.Array.getLength(raw); List<List<Double>> rows = new ArrayList<>();
            for (int i=0;i<n;i++) { Object row = java.lang.reflect.Array.get(raw,i); if (!(row instanceof double[])) return null; List<Double> vals=new ArrayList<>(); for(double v:(double[])row) vals.add(v); rows.add(vals); }
            return fromRows(rows);
        }
        return null;
    }
    private static Double number(Object value) {
        if (value instanceof Number) { double d=((Number)value).doubleValue(); return Double.isFinite(d)?d:null; }
        if (value instanceof String) try { double d=Double.parseDouble(((String)value).trim()); return Double.isFinite(d)?d:null; } catch (RuntimeException ignored) {}
        return null;
    }
    private static double[][] fromRows(List<List<Double>> rows) {
        if (rows.size()<2) return null; int cols=rows.get(0).size(); if(cols<2) return null;
        double[][] out=new double[rows.size()][cols];
        for(int r=0;r<rows.size();r++){ if(rows.get(r).size()!=cols)return null; for(int c=0;c<cols;c++){ Double d=rows.get(r).get(c); if(d==null||!Double.isFinite(d))return null; out[r][c]=d; } }
        return out;
    }
    /** Compatibility helper preserving the historical candidate precedence. */
    public static double[][] select(double[][] probed, double[][] mesh, double[][] activeProfile, double[][] firstProfile) {
        for (double[][] candidate : new double[][][]{probed, mesh, activeProfile, firstProfile}) if (valid(candidate)) return candidate;
        return null;
    }

    public static boolean valid(double[][] m) {
        if(m==null||m.length<2||m[0]==null||m[0].length<2)return false; int cols=m[0].length;
        for(double[] row:m){if(row==null||row.length!=cols)return false;for(double d:row)if(!Double.isFinite(d))return false;} return true;
    }
    public static double[][] copy(double[][] m) { if(!valid(m))return null; double[][] c=new double[m.length][];for(int i=0;i<m.length;i++)c[i]=m[i].clone();return c; }
    public static double[] project(double x,double y,double z,double angle,double zScale) { double ey=y-z*zScale;return new double[]{x*Math.cos(angle)-ey*Math.sin(angle),x*Math.sin(angle)+ey*Math.cos(angle)}; }
    public static double[] analyze(double[][] m) { if(m==null)return null;double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;for(double[] row:m)if(row!=null)for(double v:row)if(Double.isFinite(v)){min=Math.min(min,v);max=Math.max(max,v);}return min==Double.POSITIVE_INFINITY?null:new double[]{min,max,max-min}; }
}
