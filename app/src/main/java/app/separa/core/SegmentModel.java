package app.separa.core;

public interface SegmentModel extends AutoCloseable {
    int segment();
    int stems();
    /** in[2][segment] -> out[stems][2][segment] (sobrescreve out). */
    void run(float[][] in, float[][][] out) throws Exception;
    @Override void close() throws Exception;
}
