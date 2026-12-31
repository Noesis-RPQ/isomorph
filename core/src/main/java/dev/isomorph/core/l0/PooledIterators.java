package dev.isomorph.core.l0;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

public final class PooledIterators {
    private static final int ARRAY_SLOTS = 32;
    private static final int LIST_SLOTS = 16;

    private static final ThreadLocal<Pool> POOL = ThreadLocal.withInitial(Pool::new);
    private static volatile Thread renderThread;
    private static final Pool RENDER_POOL = new Pool();

    private PooledIterators() {}

    public static void bindRenderThread(Thread thread) {
        renderThread = thread;
    }

    private static Pool currentPool() {
        return Thread.currentThread() == renderThread ? RENDER_POOL : POOL.get();
    }

    @SuppressWarnings("unchecked")
    public static <T> Iterator<T> acquireArray(Object[] array, int length) {
        Pool p = currentPool();
        int avail = p.arrayAvail;
        if (avail == 0) {
            return null;
        }
        int slot = Integer.numberOfTrailingZeros(avail);
        p.arrayAvail = avail & ~(1 << slot);
        ArrayIter it = p.arrayIters[slot];
        it.array = array;
        it.index = 0;
        it.end = length;
        return (Iterator<T>) it;
    }

    @SuppressWarnings("unchecked")
    public static <T> Iterator<T> acquireList(List<T> list) {
        Pool p = currentPool();
        int avail = p.listAvail;
        if (avail == 0) {
            return null;
        }
        int slot = Integer.numberOfTrailingZeros(avail);
        p.listAvail = avail & ~(1 << slot);
        ListIter it = p.listIters[slot];
        it.list = list;
        it.index = 0;
        it.end = list.size();
        return (Iterator<T>) it;
    }

    private static final class Pool {
        int arrayAvail = -1;
        int listAvail = (1 << LIST_SLOTS) - 1;
        final ArrayIter[] arrayIters = new ArrayIter[ARRAY_SLOTS];
        final ListIter[] listIters = new ListIter[LIST_SLOTS];

        Pool() {
            for (int i = 0; i < ARRAY_SLOTS; i++) {
                arrayIters[i] = new ArrayIter(this, 1 << i);
            }
            for (int i = 0; i < LIST_SLOTS; i++) {
                listIters[i] = new ListIter(this, 1 << i);
            }
        }
    }

    private static final class ArrayIter implements Iterator<Object> {
        private final Pool pool;
        private final int bit;
        Object[] array;
        int index;
        int end;

        ArrayIter(Pool pool, int bit) {
            this.pool = pool;
            this.bit = bit;
        }

        @Override
        public boolean hasNext() {
            if (this.index < this.end) {
                return true;
            }
            this.array = null;
            this.pool.arrayAvail |= this.bit;
            return false;
        }

        @Override
        public Object next() {
            int i = this.index;
            if (i >= this.end) {
                throw new NoSuchElementException();
            }
            this.index = i + 1;
            return this.array[i];
        }
    }

    private static final class ListIter implements Iterator<Object> {
        private final Pool pool;
        private final int bit;
        List<?> list;
        int index;
        int end;

        ListIter(Pool pool, int bit) {
            this.pool = pool;
            this.bit = bit;
        }

        @Override
        public boolean hasNext() {
            if (this.index < this.end) {
                return true;
            }
            this.list = null;
            this.pool.listAvail |= this.bit;
            return false;
        }

        @Override
        public Object next() {
            int i = this.index;
            if (i >= this.end) {
                throw new NoSuchElementException();
            }
            this.index = i + 1;
            return this.list.get(i);
        }
    }
}
