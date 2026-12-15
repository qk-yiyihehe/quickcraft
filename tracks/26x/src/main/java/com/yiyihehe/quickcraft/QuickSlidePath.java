package com.yiyihehe.quickcraft;

public final class QuickSlidePath {
    private double x;
    private double y;

    public QuickSlidePath(double x, double y) {
        this.x = x;
        this.y = y;
    }

    public void move(double nextX, double nextY, Visitor visitor) {
        double startX = x;
        double startY = y;
        x = nextX;
        y = nextY;
        double dx = x - startX;
        double dy = y - startY;
        if (!Double.isFinite(dx) || !Double.isFinite(dy)) {
            return;
        }

        // GUI 命中框以整数像素为边界。两轴同时越界时直接进入斜对格，避免误操作仅擦到角点的邻格。
        int px = (int) Math.floor(startX);
        int py = (int) Math.floor(startY);
        int endX = (int) Math.floor(x);
        int endY = (int) Math.floor(y);
        int stepX = Integer.compare(endX, px);
        int stepY = Integer.compare(endY, py);
        while (px != endX || py != endY) {
            double tx = px == endX ? Double.POSITIVE_INFINITY : (px + (stepX > 0 ? 1 : 0) - startX) / dx;
            double ty = py == endY ? Double.POSITIVE_INFINITY : (py + (stepY > 0 ? 1 : 0) - startY) / dy;
            if (tx <= ty) {
                px += stepX;
            }
            if (ty <= tx) {
                py += stepY;
            }
            visitor.visit(px, py);
        }
    }

    @FunctionalInterface
    public interface Visitor {
        void visit(int x, int y);
    }
}
