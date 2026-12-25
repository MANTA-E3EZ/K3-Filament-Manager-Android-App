package com.example.cfstag;

public class BedMeshLogicTest {
    public static void main(String[] args) {
        double[] stats = BedMeshLogic.analyze(new double[][]{{-0.12, 0.0}, {0.08, 0.18}});
        assert stats != null && Math.abs(stats[0] + 0.12) < 1e-9;
        assert Math.abs(stats[1] - 0.18) < 1e-9;
        assert Math.abs(stats[2] - 0.30) < 1e-9;
        assert BedMeshLogic.analyze(null) == null;
        assert BedMeshLogic.analyze(new double[][]{null, {Double.NaN, Double.POSITIVE_INFINITY}}) == null;
        assert Math.abs(BedMeshLogic.analyze(new double[][]{{0.05, 0.05}})[2]) < 1e-9;
        double[][] probed={{1,2},{3,4}}, stored={{8,9},{10,11}};
        assert BedMeshLogic.select(probed, stored, null, null) == probed;
        assert BedMeshLogic.select(null, null, null, stored) == stored;
        assert BedMeshLogic.select(new double[][]{{1,Double.NaN},{2,3}}, null, null, stored) == stored;
        assert BedMeshLogic.select(new double[][]{{1,2,3},{4,5}}, null, null, stored) == stored;
        assert BedMeshLogic.matrix("0.1, 0.2\n0.3, 0.4")[1][1] == 0.4;
        java.util.Map<String,Object> active = new java.util.LinkedHashMap<>();
        active.put("probed_matrix", java.util.Arrays.asList(java.util.Arrays.asList(1,2), java.util.Arrays.asList(3,4)));
        java.util.Map<String,Object> config = new java.util.LinkedHashMap<>();
        config.put("settings", java.util.Collections.singletonMap("bed_mesh default", java.util.Collections.singletonMap("points", "5, 6\n7, 8")));
        BedMeshLogic.Result selected = BedMeshLogic.parse(active, config, stored);
        assert selected.source.equals("active") && selected.matrix[0][0] == 1;
        BedMeshLogic.Result saved = BedMeshLogic.parse(null, config, stored);
        assert saved.source.equals("saved") && saved.matrix[1][1] == 8;
        BedMeshLogic.Result cached = BedMeshLogic.parse(null, null, stored);
        assert cached.source.equals("cache") && cached.matrix[0][0] == 8;
        assert BedMeshLogic.parse(null, null, null) == null;
        double[] p = BedMeshLogic.project(1, 2, 0, 0, 10);
        assert Math.abs(p[0]-1)<1e-9 && Math.abs(p[1]-2)<1e-9;
        double[] elevated = BedMeshLogic.project(1, 2, 1, 0, 10);
        assert Math.abs(elevated[1]+8)<1e-9;
        System.out.println("BedMeshLogic JVM assertions PASSED");
    }
}
