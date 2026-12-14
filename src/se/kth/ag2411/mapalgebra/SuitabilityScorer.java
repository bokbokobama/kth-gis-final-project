package se.kth.ag2411.mapalgebra;

import java.util.Arrays;
import java.util.List;

public final class SuitabilityScorer {
    private SuitabilityScorer() {
    }

    public static Result calculate(List<Criterion> criteria, String scoreName, String hotspotName) {
        return calculate(criteria, null, scoreName, hotspotName);
    }

    public static Result calculate(List<Criterion> criteria, Layer ineligibleMask,
                                   String scoreName, String hotspotName) {
        return calculate(criteria, ineligibleMask, null, scoreName, hotspotName);
    }

    public static Result calculate(List<Criterion> criteria, Layer ineligibleMask, Layer validDomain,
                                   String scoreName, String hotspotName) {
        if (criteria == null || criteria.isEmpty()) {
            throw new IllegalArgumentException("At least one suitability criterion is required.");
        }

        Layer reference = null;
        boolean hasPositiveWeight = false;
        for (Criterion criterion : criteria) {
            if (criterion == null || criterion.layers.length == 0) {
                throw new IllegalArgumentException("Every criterion must select a raster layer.");
            }
            for (Layer layer : criterion.layers) {
                validateLayer(layer);
                if (reference == null) {
                    reference = layer;
                } else {
                    requireSameGrid(reference, layer);
                }
            }
            hasPositiveWeight |= criterion.importance > 0;
        }
        if (!hasPositiveWeight) {
            throw new IllegalArgumentException("At least one criterion must have positive importance.");
        }
        if (ineligibleMask != null) {
            validateLayer(ineligibleMask);
            requireSameGrid(reference, ineligibleMask);
        }
        if (validDomain != null) {
            validateLayer(validDomain);
            requireSameGrid(reference, validDomain);
        }

        int cellCount = reference.values.length;
        double[] scores = new double[cellCount];
        boolean[] hasScore = new boolean[cellCount];
        for (Criterion criterion : criteria) {
            if (criterion.importance == 0) {
                continue;
            }
            double[] minimums = new double[criterion.layers.length];
            double[] maximums = new double[criterion.layers.length];
            boolean hasValidValues = false;
            for (int layerIndex = 0; layerIndex < criterion.layers.length; layerIndex++) {
                Layer layer = criterion.layers[layerIndex];
                minimums[layerIndex] = Double.POSITIVE_INFINITY;
                maximums[layerIndex] = Double.NEGATIVE_INFINITY;
                double minimum = layer.getMinimumValue();
                double maximum = layer.getMaximumValue();
                if (!Double.isNaN(minimum) && !Double.isNaN(maximum)) {
                    minimums[layerIndex] = minimum;
                    maximums[layerIndex] = maximum;
                }
                hasValidValues |= minimums[layerIndex] != Double.POSITIVE_INFINITY;
            }
            if (!hasValidValues) {
                continue;
            }

            for (int i = 0; i < cellCount; i++) {
                double closenessSum = 0;
                int validLayerCount = 0;
                for (int layerIndex = 0; layerIndex < criterion.layers.length; layerIndex++) {
                    Layer layer = criterion.layers[layerIndex];
                    double value = layer.values[i];
                    if (minimums[layerIndex] == Double.POSITIVE_INFINITY
                            || !isValid(value, layer.nullValue)) {
                        continue;
                    }
                    double range = maximums[layerIndex] - minimums[layerIndex];
                    double closeness;
                    if (criterion.directional) {
                        double position = 1;
                        if (!Double.isNaN(criterion.directionalRadius)) {
                            position = Math.max(0, Math.min(1, value / criterion.directionalRadius));
                        } else if (range == 0) {
                            position = 1;
                        } else {
                            if (Double.isFinite(range)) {
                                position = (value - minimums[layerIndex]) / range;
                            } else {
                                double scale = Math.max(Math.abs(minimums[layerIndex]),
                                        Math.max(Math.abs(maximums[layerIndex]), Math.abs(value)));
                                position = (value / scale - minimums[layerIndex] / scale)
                                        / (maximums[layerIndex] / scale - minimums[layerIndex] / scale);
                            }
                        }
                        closeness = 0.5 + criterion.directionalPreference / 100.0 * (position - 0.5);
                    } else if (range == 0) {
                        closeness = value == criterion.optimalValues[layerIndex] ? 1 : 0;
                    } else {
                        double normalizedDistance;
                        if (Double.isFinite(range)) {
                            normalizedDistance = Math.abs(value - criterion.optimalValues[layerIndex]) / range;
                        } else {
                            double scale = Math.max(Math.abs(criterion.optimalValues[layerIndex]),
                                    Math.max(Math.abs(minimums[layerIndex]), Math.abs(maximums[layerIndex])));
                            normalizedDistance = Math.abs(value / scale - criterion.optimalValues[layerIndex] / scale)
                                    / (maximums[layerIndex] / scale - minimums[layerIndex] / scale);
                        }
                        closeness = Math.max(0, Math.min(1, 1 - normalizedDistance));
                    }
                    closenessSum += Math.pow(closeness, criterion.curveExponent);
                    validLayerCount++;
                }
                if (validLayerCount > 0) {
                    scores[i] += criterion.importance * (closenessSum / validLayerCount);
                    hasScore[i] = true;
                }
            }
        }

        double outputNoData = reference.nullValue < 0 ? reference.nullValue : -9999;
        Layer scoreLayer = new Layer(scoreName, reference.nRows, reference.nCols,
                reference.origin.clone(), reference.resolution, outputNoData);
        Layer hotspotLayer = new Layer(hotspotName, reference.nRows, reference.nCols,
                reference.origin.clone(), reference.resolution, outputNoData);
        Arrays.fill(scoreLayer.values, scoreLayer.nullValue);
        Arrays.fill(hotspotLayer.values, hotspotLayer.nullValue);
        double highestScore = Double.NEGATIVE_INFINITY;
        int highestCellCount = 0;
        for (int i = 0; i < cellCount; i++) {
            if (!hasScore[i] || !Double.isFinite(scores[i])
                    || !isEligible(ineligibleMask, i) || !isInValidDomain(validDomain, i)) {
                continue;
            }
            scoreLayer.values[i] = scores[i];
            highestScore = Math.max(highestScore, scores[i]);
        }
        if (highestScore == Double.NEGATIVE_INFINITY) {
            throw new IllegalArgumentException("No criterion contains valid, positively weighted raster cells.");
        }
        scoreLayer.refreshRange();

        double tieTolerance = Math.max(1, Math.abs(highestScore)) * 1e-12;
        for (int i = 0; i < cellCount; i++) {
            if (scoreLayer.values[i] != outputNoData
                    && Math.abs(scores[i] - highestScore) <= tieTolerance) {
                hotspotLayer.values[i] = 1;
                highestCellCount++;
            }
        }
        hotspotLayer.refreshRange();
        return new Result(scoreLayer, hotspotLayer, highestScore, highestCellCount);
    }

    private static void validateLayer(Layer layer) {
        if (layer.nRows <= 0 || layer.nCols <= 0 || layer.values == null
                || layer.values.length != (long) layer.nRows * layer.nCols
                || layer.origin == null || layer.origin.length < 2
                || !Double.isFinite(layer.resolution)) {
            throw new IllegalArgumentException("Criteria must use valid raster grids.");
        }
    }

    private static void requireSameGrid(Layer first, Layer second) {
        if (first.nRows != second.nRows || first.nCols != second.nCols
                || Double.compare(first.resolution, second.resolution) != 0
                || Double.compare(first.origin[0], second.origin[0]) != 0
                || Double.compare(first.origin[1], second.origin[1]) != 0) {
            throw new IllegalArgumentException("All criteria must use matching dimensions and cell alignment.");
        }
    }

    private static boolean isValid(double value, double noDataValue) {
        return value != noDataValue && Double.isFinite(value);
    }

    private static boolean isEligible(Layer ineligibleMask, int index) {
        if (ineligibleMask == null) {
            return true;
        }
        double value = ineligibleMask.values[index];
        return isValid(value, ineligibleMask.nullValue) && value == 0;
    }

    private static boolean isInValidDomain(Layer validDomain, int index) {
        return validDomain == null || isValid(validDomain.values[index], validDomain.nullValue);
    }

    public static final class Criterion {
        private final Layer[] layers;
        private final double importance;
        private final double[] optimalValues;
        private final double curveExponent;
        private final boolean directional;
        private final int directionalPreference;
        private final double directionalRadius;

        public Criterion(Layer layer, double importance, double optimalValue) {
            this(new Layer[]{layer}, importance, new double[]{optimalValue}, 1);
        }

        public Criterion(Layer layer, double importance, double optimalValue, double curveExponent) {
            this(new Layer[]{layer}, importance, new double[]{optimalValue}, curveExponent);
        }

        public Criterion(Layer firstLayer, Layer secondLayer, double importance,
                         double firstOptimalValue, double secondOptimalValue) {
            this(new Layer[]{firstLayer, secondLayer}, importance,
                    new double[]{firstOptimalValue, secondOptimalValue}, 1);
        }

        public Criterion(Layer layer, double importance, boolean positive, double curveExponent) {
            this(new Layer[]{layer}, importance, new double[]{0}, curveExponent,
                    true, positive ? 100 : -100, Double.NaN);
        }

        public static Criterion withDirectionalPreference(Layer layer, double importance,
                                                           int preference, double curveExponent) {
            return new Criterion(new Layer[]{layer}, importance, new double[]{0}, curveExponent,
                    true, preference, Double.NaN);
        }

        public static Criterion withSignedDirectionalImportance(Layer layer, int signedImportance,
                                                                 double curveExponent) {
            return withSignedDirectionalImportanceAndRadius(layer, signedImportance, Double.NaN, curveExponent);
        }

        public static Criterion withSignedDirectionalImportanceAndRadius(Layer layer, int signedImportance,
                                                                          double radius, double curveExponent) {
            if (signedImportance < -100 || signedImportance > 100) {
                throw new IllegalArgumentException("Signed directional importance must be between -100 and 100.");
            }
            double importance = Math.abs(signedImportance) / 100.0;
            int preference = Integer.compare(signedImportance, 0) * 100;
            return new Criterion(new Layer[]{layer}, importance, new double[]{0}, curveExponent,
                    true, preference, radius);
        }

        public static Criterion withDirectionalPreferenceAndRadius(Layer layer, double importance,
                                                                    int preference, double radius,
                                                                    double curveExponent) {
            return new Criterion(new Layer[]{layer}, importance, new double[]{0}, curveExponent,
                    true, preference, radius);
        }

        private Criterion(Layer[] layers, double importance, double[] optimalValues, double curveExponent) {
            this(layers, importance, optimalValues, curveExponent, false, 0, Double.NaN);
        }

        private Criterion(Layer[] layers, double importance, double[] optimalValues, double curveExponent,
                          boolean directional, int directionalPreference, double directionalRadius) {
            if (layers == null || layers.length == 0 || optimalValues == null
                    || optimalValues.length != layers.length
                    || !Double.isFinite(importance) || importance < 0 || importance > 1
                    || !Double.isFinite(curveExponent) || curveExponent <= 0
                    || (directional && (directionalPreference < -100 || directionalPreference > 100))
                    || (!Double.isNaN(directionalRadius)
                    && (!Double.isFinite(directionalRadius) || directionalRadius <= 0))) {
                throw new IllegalArgumentException("Criterion layer, importance, and optimum must be valid.");
            }
            for (int i = 0; i < layers.length; i++) {
                if (layers[i] == null || !Double.isFinite(optimalValues[i])) {
                    throw new IllegalArgumentException("Criterion layer, importance, and optimum must be valid.");
                }
            }
            this.layers = layers.clone();
            this.importance = importance;
            this.optimalValues = optimalValues.clone();
            this.curveExponent = curveExponent;
            this.directional = directional;
            this.directionalPreference = directionalPreference;
            this.directionalRadius = directionalRadius;
        }
    }

    public static final class Result {
        private final Layer scoreLayer;
        private final Layer hotspotLayer;
        private final double highestScore;
        private final int highestCellCount;

        private Result(Layer scoreLayer, Layer hotspotLayer, double highestScore, int highestCellCount) {
            this.scoreLayer = scoreLayer;
            this.hotspotLayer = hotspotLayer;
            this.highestScore = highestScore;
            this.highestCellCount = highestCellCount;
        }

        public Layer getScoreLayer() {
            return scoreLayer;
        }

        public Layer getHotspotLayer() {
            return hotspotLayer;
        }

        public double getHighestScore() {
            return highestScore;
        }

        public int getHighestCellCount() {
            return highestCellCount;
        }
    }
}