package dev.isomorph.core.visibility;

import java.util.Arrays;

public final class KineticMask {
    private static final float MARGIN_EPS = 1e-3f;

    private float anchorX;
    private float anchorY;
    private float anchorZ;
    private long worldEpoch;

    private int[] heapIds;
    private float[] heapRadii;
    private int size;

    private int[] idToPos;

    public KineticMask(int initialCapacity, int maxTargetId) {
        int cap = Math.max(16, initialCapacity);
        this.heapIds = new int[cap];
        this.heapRadii = new float[cap];
        this.idToPos = new int[Math.max(16, maxTargetId)];
        Arrays.fill(this.idToPos, -1);
    }

    public int size() { return size; }
    public long worldEpoch() { return worldEpoch; }

    public void reset(float camX, float camY, float camZ, long newWorldEpoch) {
        for (int i = 0; i < size; i++) {
            int id = heapIds[i];
            if (id >= 0 && id < idToPos.length) {
                idToPos[id] = -1;
            }
        }
        this.size = 0;
        this.anchorX = camX;
        this.anchorY = camY;
        this.anchorZ = camZ;
        this.worldEpoch = newWorldEpoch;
    }

    public float cameraDrift(float camX, float camY, float camZ) {
        float dx = Math.abs(camX - anchorX);
        float dy = Math.abs(camY - anchorY);
        float dz = Math.abs(camZ - anchorZ);
        return Math.max(dx, Math.max(dy, dz));
    }

    public float peekMinRadius() {
        return size == 0 ? Float.POSITIVE_INFINITY : heapRadii[0];
    }

    public boolean isCertifiedHidden(int targetId) {
        return targetId >= 0 && targetId < idToPos.length && idToPos[targetId] >= 0;
    }

    public void certifyHidden(int targetId, float safeRadius) {
        if (targetId < 0 || safeRadius <= 0.0f) return;
        ensureIdCapacity(targetId);
        int existing = idToPos[targetId];
        if (existing >= 0) {
            float old = heapRadii[existing];
            heapRadii[existing] = safeRadius;
            if (safeRadius < old) siftUp(existing);
            else siftDown(existing);
            return;
        }
        if (size == heapIds.length) {
            int next = heapIds.length << 1;
            heapIds = Arrays.copyOf(heapIds, next);
            heapRadii = Arrays.copyOf(heapRadii, next);
        }
        int pos = size++;
        heapIds[pos] = targetId;
        heapRadii[pos] = safeRadius;
        idToPos[targetId] = pos;
        siftUp(pos);
    }

    public void revoke(int targetId) {
        if (targetId < 0 || targetId >= idToPos.length) return;
        int pos = idToPos[targetId];
        if (pos < 0) return;
        removeAt(pos);
    }

    public int expireForCamera(float camX, float camY, float camZ, int[] outExpired) {
        if (size == 0) return 0;
        float drift = cameraDrift(camX, camY, camZ);
        if (drift < heapRadii[0]) {
            return 0;
        }
        int popped = 0;
        while (size > 0 && heapRadii[0] <= drift && popped < outExpired.length) {
            outExpired[popped++] = heapIds[0];
            removeAt(0);
        }
        return popped;
    }

    public static float computeWallSafeRadius(
            int axis, float wallCoord, float wMinU, float wMaxU, float wMinV, float wMaxV,
            float cx, float cy, float cz,
            float bMinX, float bMinY, float bMinZ,
            float bMaxX, float bMaxY, float bMaxZ) {
        float cD, cU, cV, bMinD, bMaxD, bMinU, bMaxU, bMinV, bMaxV;
        if (axis == 0) {
            cD = cx; cU = cy; cV = cz;
            bMinD = bMinX; bMaxD = bMaxX; bMinU = bMinY; bMaxU = bMaxY; bMinV = bMinZ; bMaxV = bMaxZ;
        } else if (axis == 1) {
            cD = cy; cU = cz; cV = cx;
            bMinD = bMinY; bMaxD = bMaxY; bMinU = bMinZ; bMaxU = bMaxZ; bMinV = bMinX; bMaxV = bMaxX;
        } else {
            cD = cz; cU = cx; cV = cy;
            bMinD = bMinZ; bMaxD = bMaxZ; bMinU = bMinX; bMaxU = bMaxX; bMinV = bMinY; bMaxV = bMaxY;
        }

        if (cD > wallCoord) {
            cD = -cD;
            wallCoord = -wallCoord;
            float tMin = -bMaxD, tMax = -bMinD;
            bMinD = tMin;
            bMaxD = tMax;
        }
        float maxDistToWall = wallCoord - cD - MARGIN_EPS;
        if (maxDistToWall <= 0.0f || bMinD <= wallCoord + MARGIN_EPS) {
            return 0.0f;
        }

        if (!isSafeAtRadius(0.0f, wallCoord, wMinU, wMaxU, wMinV, wMaxV,
                cD, cU, cV, bMinD, bMaxD, bMinU, bMaxU, bMinV, bMaxV)) {
            return 0.0f;
        }

        float lo = 0.0f;
        float hi = maxDistToWall;
        for (int iter = 0; iter < 16; iter++) {
            float mid = (lo + hi) * 0.5f;
            if (isSafeAtRadius(mid, wallCoord, wMinU, wMaxU, wMinV, wMaxV,
                    cD, cU, cV, bMinD, bMaxD, bMinU, bMaxU, bMinV, bMaxV)) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return Math.max(0.0f, lo - MARGIN_EPS);
    }

    static boolean isSafeAtRadius(
            float r, float wallD, float wMinU, float wMaxU, float wMinV, float wMaxV,
            float cD, float cU, float cV,
            float bMinD, float bMaxD, float bMinU, float bMaxU, float bMinV, float bMaxV) {
        float eMaxD = cD + r;
        if (eMaxD >= wallD - MARGIN_EPS) return false;
        float eMinD = cD - r;

        float tMin = (wallD - eMaxD) / (bMaxD - eMaxD);
        float tMax = (wallD - eMinD) / (bMinD - eMinD);

        float eMinU = cU - r, eMaxU = cU + r;
        float projMinU = Math.min((1.0f - tMin) * eMinU + tMin * bMinU, (1.0f - tMax) * eMinU + tMax * bMinU);
        float projMaxU = Math.max((1.0f - tMin) * eMaxU + tMin * bMaxU, (1.0f - tMax) * eMaxU + tMax * bMaxU);
        if (projMinU < wMinU + MARGIN_EPS || projMaxU > wMaxU - MARGIN_EPS) {
            return false;
        }

        float eMinV = cV - r, eMaxV = cV + r;
        float projMinV = Math.min((1.0f - tMin) * eMinV + tMin * bMinV, (1.0f - tMax) * eMinV + tMax * bMinV);
        float projMaxV = Math.max((1.0f - tMin) * eMaxV + tMin * bMaxV, (1.0f - tMax) * eMaxV + tMax * bMaxV);
        return projMinV >= wMinV + MARGIN_EPS && projMaxV <= wMaxV - MARGIN_EPS;
    }

    private void removeAt(int pos) {
        int removedId = heapIds[pos];
        idToPos[removedId] = -1;
        int last = --size;
        if (pos < last) {
            int movedId = heapIds[last];
            float movedR = heapRadii[last];
            heapIds[pos] = movedId;
            heapRadii[pos] = movedR;
            idToPos[movedId] = pos;
            if (pos > 0 && movedR < heapRadii[(pos - 1) >>> 1]) {
                siftUp(pos);
            } else {
                siftDown(pos);
            }
        }
    }

    private void siftUp(int i) {
        int id = heapIds[i];
        float r = heapRadii[i];
        while (i > 0) {
            int p = (i - 1) >>> 1;
            if (r >= heapRadii[p]) break;
            int pid = heapIds[p];
            heapIds[i] = pid;
            heapRadii[i] = heapRadii[p];
            idToPos[pid] = i;
            i = p;
        }
        heapIds[i] = id;
        heapRadii[i] = r;
        idToPos[id] = i;
    }

    private void siftDown(int i) {
        int id = heapIds[i];
        float r = heapRadii[i];
        int half = size >>> 1;
        while (i < half) {
            int child = (i << 1) + 1;
            int right = child + 1;
            if (right < size && heapRadii[right] < heapRadii[child]) {
                child = right;
            }
            if (r <= heapRadii[child]) break;
            int cid = heapIds[child];
            heapIds[i] = cid;
            heapRadii[i] = heapRadii[child];
            idToPos[cid] = i;
            i = child;
        }
        heapIds[i] = id;
        heapRadii[i] = r;
        idToPos[id] = i;
    }

    private void ensureIdCapacity(int id) {
        if (id >= idToPos.length) {
            int oldLen = idToPos.length;
            int next = Math.max(id + 1, oldLen << 1);
            idToPos = Arrays.copyOf(idToPos, next);
            Arrays.fill(idToPos, oldLen, next, -1);
        }
    }
}
