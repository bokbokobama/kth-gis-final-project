
package se.kth.ag2411.mapalgebra;

import javax.imageio.ImageIO;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.text.DecimalFormat;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.util.*;
import java.io.IOException;
import java.util.function.DoublePredicate;

public class Layer {

    // Attributes
    public String name;
    public int nRows;
    public int nCols;
    public double[] origin = new double[2];
    public double resolution;
    public double[] values;
    public double nullValue;
    private double minimumValue = Double.NaN;
    private double maximumValue = Double.NaN;
    private boolean rangeInitialized;

    private final DecimalFormat format = new DecimalFormat("0.##########");

    public Layer(String layerName, String filepath) {
        this(layerName, filepath, Double.NaN, Double.NaN);
    }

    public Layer(String layerName, String filepath, double minimum, double maximum) {
        name = layerName;
        boolean calibrated = !Double.isNaN(minimum) || !Double.isNaN(maximum);
        if (calibrated && (!Double.isFinite(minimum) || !Double.isFinite(maximum)
                || minimum > maximum)) {
            throw new IllegalArgumentException("Calibration bounds must be finite and ordered.");
        }

        File file = new File(filepath);
        if (filepath.toLowerCase(Locale.ROOT).endsWith(".bmp")) {
            try {
                loadBitmap(file, calibrated, minimum, maximum);
            } catch (IOException e) {
                throw new IllegalArgumentException("Unable to read bitmap: " + filepath, e);
            }
            return;
        }
        if (calibrated) {
            throw new IllegalArgumentException("Value calibration is only supported for bitmap rasters.");
        }

        try (Scanner scanner = new Scanner(file)) {

            // Read ASCII raster header
            scanner.next();
            nCols = scanner.nextInt(); scanner.next();
            nRows = scanner.nextInt(); scanner.next();
            origin[0] = scanner.nextDouble(); scanner.next();
            origin[1] = scanner.nextDouble(); scanner.next();
            resolution = scanner.nextDouble(); scanner.next();
            nullValue = scanner.nextDouble();

            // Validate dimensions
            if (nRows <= 0 || nCols <= 0) {
                throw new IllegalArgumentException("Invalid raster dimensions.");
            }

            // Read raster values
            values = new double[nRows*nCols];

            for (int i = 0; i < nRows*nCols; i++) {
                if (!scanner.hasNextDouble()) {
                    throw new IllegalArgumentException("Not enough raster values in file.");
                }
                values[i] = scanner.nextDouble();
            }

        } catch (FileNotFoundException e) {
            throw new IllegalArgumentException("File not found: " + filepath, e);
        }
        refreshRange();
    }

    private void loadBitmap(File file, boolean calibrated, double calibrationMinimum,
                            double calibrationMaximum) throws IOException {
        BufferedImage image = readImage(file.getPath());
        if (image == null) {
            throw new IllegalArgumentException("File is not a readable bitmap: " + file.getPath());
        }

        nRows = image.getHeight();
        nCols = image.getWidth();
        long cellCount = (long) nRows * nCols;
        if (nRows <= 0 || nCols <= 0 || cellCount > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid bitmap dimensions.");
        }
        resolution = 1;
        nullValue = -9999;
        values = new double[(int) cellCount];

        for (int row = 0; row < nRows; row++) {
            for (int column = 0; column < nCols; column++) {
                int pixel = image.getRGB(column, row);
                int index = row * nCols + column;
                if ((pixel >>> 24) == 0) {
                    values[index] = nullValue;
                } else {
                    int red = (pixel >>> 16) & 0xff;
                    int green = (pixel >>> 8) & 0xff;
                    int blue = pixel & 0xff;
                    double intensity = (299 * red + 587 * green + 114 * blue) / 1000.0;
                    values[index] = calibrated
                            ? calibrationMinimum + intensity * (calibrationMaximum - calibrationMinimum) / 255.0
                            : intensity;
                }
            }
        }
        if (calibrated) {
            setDataRange(calibrationMinimum, calibrationMaximum);
        } else {
            refreshRange();
        }
    }

    static BufferedImage readImage(String filepath) throws IOException {
        File file = new File(filepath);
        if (file.isFile()) {
            return ImageIO.read(file);
        }

        String resourcePath = filepath.replace('\\', '/');
        while (resourcePath.startsWith("/")) {
            resourcePath = resourcePath.substring(1);
        }
        String fileName = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
        String[] resourcePaths = {resourcePath, "data/" + fileName, fileName};
        ClassLoader classLoader = Layer.class.getClassLoader();
        for (String path : resourcePaths) {
            try (InputStream input = classLoader.getResourceAsStream(path)) {
                if (input != null) {
                    return ImageIO.read(input);
                }
            }
        }
        throw new FileNotFoundException("File not found: " + filepath);
    }

    public Layer(String name, int nRows, int nCols, double[] origin, double resolution, double nullValue) {
        this.name = name;
        this.nRows = nRows;
        this.nCols = nCols;
        this.origin = origin;
        this.resolution = resolution;
        this.values = new double[nRows*nCols];
        this.nullValue = nullValue;
    }

    public double getMinimumValue() {
        ensureRange();
        return minimumValue;
    }

    public double getMaximumValue() {
        ensureRange();
        return maximumValue;
    }

    public void setDataRange(double minimum, double maximum) {
        if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum > maximum) {
            throw new IllegalArgumentException("Data range must be finite and ordered.");
        }
        minimumValue = minimum;
        maximumValue = maximum;
        rangeInitialized = true;
    }

    public void refreshRange() {
        minimumValue = Double.POSITIVE_INFINITY;
        maximumValue = Double.NEGATIVE_INFINITY;
        if (values != null) {
            for (double value : values) {
                if (isValid(value, nullValue)) {
                    minimumValue = Math.min(minimumValue, value);
                    maximumValue = Math.max(maximumValue, value);
                }
            }
        }
        if (minimumValue == Double.POSITIVE_INFINITY) {
            minimumValue = Double.NaN;
            maximumValue = Double.NaN;
        }
        rangeInitialized = true;
    }

    private void ensureRange() {
        if (!rangeInitialized) {
            refreshRange();
        }
    }

    public void print() {
        System.out.println("ncols         " + nCols);
        System.out.println("nrows         " + nRows);
        System.out.println("xllcorner     " + format.format(origin[0]));
        System.out.println("yllcorner     " + format.format(origin[1]));
        System.out.println("cellsize      " + format.format(resolution));
        System.out.println("NODATA_value  " + format.format(nullValue));

        for (int i = 0; i < nRows*nCols; i++) {
            System.out.print(format.format(values[i]) + " ");
            if ((i+1) % nCols == 0) {
                System.out.println();
            }
        }
    }

    public void save(String outputFileName) {
        if (!outputFileName.endsWith(".asc")) {
            outputFileName += ".asc";
        }

        try (PrintWriter writer = new PrintWriter(outputFileName)) {
            writer.println("ncols         " + nCols);
            writer.println("nrows         " + nRows);
            writer.println("xllcorner     " + format.format(origin[0]));
            writer.println("yllcorner     " + format.format(origin[1]));
            writer.println("cellsize      " + format.format(resolution));
            writer.println("NODATA_value  " + format.format(nullValue));

            for (int i = 0; i < nRows*nCols; i++) {
                writer.print(format.format(values[i]) + " ");
                if ((i+1) % nCols == 0) {
                    writer.println();
                }
            }

        } catch (FileNotFoundException e) {
            throw new IllegalArgumentException("Unable to save raster: " + outputFileName, e);
        }
    }

    // Convert raster values into a grayscale image
    public BufferedImage toImage() {

        BufferedImage image = new BufferedImage(nCols, nRows, BufferedImage.TYPE_INT_RGB);

        WritableRaster raster = image.getRaster();

        double min = getMinimumValue();
        double max = getMaximumValue();
        for (int i = 0; i < nRows*nCols; i++) {
            int value;
            int[] color;

            if (values[i] == nullValue) {
                color = new int[] {100, 160, 120};
            } else if (max == min) {
                value = 128;
                color = new int[] {value, value, value};
            } else {
                value = (int) (255 * (max - values[i]) / (max - min));
                color = new int[] {value, value, value};
            }

            raster.setPixel(i%nCols, i/nCols, color);
        }
        return image;
    }

    // Convert selected values into a grayscale image
    public BufferedImage toImage(double[] valuesOfInterest) {
        int[][] colors = new int[valuesOfInterest.length][3];

        for(int i=0; i < valuesOfInterest.length; i++) {
            colors[i] = (generateRandomRGBColor());
        }

        // TODO actually random colors

        BufferedImage image = new BufferedImage(
                nCols, nRows, BufferedImage.TYPE_INT_RGB
        );

        WritableRaster raster = image.getRaster();

        int[] defaultColor = {255, 255, 255};
        int[] nullColor = {0, 0, 0};
        for (int i = 0; i < nRows*nCols; i++) {
            int[] color = defaultColor;
            System.out.println(values[i]);
            if (values[i] != nullValue) {
                for (int n = 0; n < valuesOfInterest.length; n++) {
                    if (values[i] == valuesOfInterest[n]) {
                        color = colors[n];
                        break;
                    }
                }
            } else {
                color = nullColor;
            }
            raster.setPixel(i/nCols, i%nCols, color);
        }
        return image;
    }

    public Layer localSum(Layer that, String resultName) {
        Layer result = new Layer(resultName, nRows, nCols, origin, resolution, nullValue);
        for (int i = 0; i < nRows*nCols; i++) {
            if(this.values[i] != nullValue && that.values[i] != nullValue) {
                result.values[i] = this.values[i] + that.values[i];
            } else {
                result.values[i] = nullValue;
            }
        }
        result.refreshRange();
        return result;
    }

    public Layer difference(Layer lyr, String resultName) {
        requireSameGrid(lyr);
        Layer result = new Layer(resultName, nRows, nCols, origin, resolution, nullValue);
        Arrays.fill(result.values, nullValue);
        for (int i = 0; i < values.length; i++) {
            if (isValid(values[i], nullValue) && isValid(lyr.values[i], lyr.nullValue)) {
                double difference = values[i] - lyr.values[i];
                if (Double.isFinite(difference)) {
                    result.values[i] = difference;
                }
            }
        }
        result.refreshRange();
        return result;
    }

    public Layer difference(double referenceValue, String resultName) {
        if (!Double.isFinite(referenceValue)) {
            throw new IllegalArgumentException("Reference value must be finite.");
        }
        Layer result = new Layer(resultName, nRows, nCols, origin, resolution, nullValue);
        Arrays.fill(result.values, nullValue);
        for (int i = 0; i < values.length; i++) {
            if (isValid(values[i], nullValue)) {
                double difference = values[i] - referenceValue;
                if (Double.isFinite(difference)) {
                    result.values[i] = difference;
                }
            }
        }
        result.refreshRange();
        return result;
    }

    public Layer extremaIndicator(String resultName) {
        Layer result = new Layer(resultName, nRows, nCols, origin, resolution, nullValue);
        Arrays.fill(result.values, nullValue);
        double minimum = Double.POSITIVE_INFINITY;
        double maximum = Double.NEGATIVE_INFINITY;
        for (double value : values) {
            if (isValid(value, nullValue)) {
                minimum = Math.min(minimum, value);
                maximum = Math.max(maximum, value);
            }
        }
        if (minimum == Double.POSITIVE_INFINITY) {
            result.refreshRange();
            return result;
        }
        for (int i = 0; i < values.length; i++) {
            double value = values[i];
            if (!isValid(value, nullValue)) {
                continue;
            }
            if (value == maximum) {
                result.values[i] = 1;
            } else if (value == minimum) {
                result.values[i] = -1;
            }
        }
        result.refreshRange();
        return result;
    }

    public Layer filterGreaterThan(double threshold, String resultName) {
        requireFiniteThreshold(threshold);
        return filterValues(resultName, value -> value > threshold);
    }

    public Layer filterLessThan(double threshold, String resultName) {
        requireFiniteThreshold(threshold);
        return filterValues(resultName, value -> value < threshold);
    }

    public Layer filterEquals(double threshold, String resultName) {
        requireFiniteThreshold(threshold);
        return filterValues(resultName, value -> value == threshold);
    }

    public Layer filterBetween(double minimum, double maximum, String resultName) {
        requireFiniteThreshold(minimum);
        requireFiniteThreshold(maximum);
        if (minimum > maximum) {
            throw new IllegalArgumentException("Minimum threshold must not exceed maximum threshold.");
        }
        return filterValues(resultName, value -> value >= minimum && value <= maximum);
    }

    public Layer focalMean(int radius, String resultName) {
        if (radius < 0 || nRows <= 0 || nCols <= 0 || values == null
                || values.length != (long) nRows * nCols
                || origin == null || origin.length < 2) {
            throw new IllegalArgumentException("Neighborhood mean requires a valid raster grid and nonnegative radius.");
        }

        Layer result = new Layer(resultName, nRows, nCols, origin.clone(), resolution, nullValue);
        Arrays.fill(result.values, nullValue);
        for (int row = 0; row < nRows; row++) {
            int firstRow = (int) Math.max(0L, (long) row - radius);
            int lastRow = (int) Math.min(nRows - 1L, (long) row + radius);
            for (int column = 0; column < nCols; column++) {
                int firstColumn = (int) Math.max(0L, (long) column - radius);
                int lastColumn = (int) Math.min(nCols - 1L, (long) column + radius);
                double sum = 0;
                int count = 0;
                for (int neighborRow = firstRow; neighborRow <= lastRow; neighborRow++) {
                    for (int neighborColumn = firstColumn; neighborColumn <= lastColumn; neighborColumn++) {
                        double value = values[neighborRow * nCols + neighborColumn];
                        if (isValid(value, nullValue)) {
                            sum += value;
                            count++;
                        }
                    }
                }
                if (count > 0) {
                    result.values[row * nCols + column] = sum / count;
                }
            }
        }
        result.refreshRange();
        return result;
    }

    public Layer distanceToValue(double targetValue, String resultName) {
        requireFiniteThreshold(targetValue);
        return distanceToMatching(value -> value == targetValue, resultName);
    }

    public Layer distanceToMatching(DoublePredicate targetPredicate, String resultName) {
        if (targetPredicate == null) {
            throw new IllegalArgumentException("A distance target predicate is required.");
        }
        if (nRows <= 0 || nCols <= 0 || values == null || values.length != (long) nRows * nCols
                || origin == null || origin.length < 2) {
            throw new IllegalArgumentException("Input raster must use a valid grid.");
        }

        Layer result = new Layer(resultName, nRows, nCols, origin.clone(), resolution, nullValue);
        Arrays.fill(result.values, nullValue);
        boolean hasTarget = false;
        for (double value : values) {
            if (isValid(value, nullValue) && targetPredicate.test(value)) {
                hasTarget = true;
                break;
            }
        }
        if (!hasTarget) {
            result.refreshRange();
            return result;
        }

        double[] verticalDistances = new double[values.length];
        int maxDimension = Math.max(nRows, nCols);
        double[] lineInput = new double[maxDimension];
        double[] lineOutput = new double[maxDimension];
        int[] locations = new int[maxDimension];
        double[] boundaries = new double[maxDimension + 1];

        for (int column = 0; column < nCols; column++) {
            for (int row = 0; row < nRows; row++) {
                int index = row * nCols + column;
                lineInput[row] = isValid(values[index], nullValue) && targetPredicate.test(values[index])
                        ? 0 : Double.POSITIVE_INFINITY;
            }
            squaredDistanceTransform(lineInput, lineOutput, nRows, locations, boundaries);
            for (int row = 0; row < nRows; row++) {
                verticalDistances[row * nCols + column] = lineOutput[row];
            }
        }

        for (int row = 0; row < nRows; row++) {
            int rowStart = row * nCols;
            System.arraycopy(verticalDistances, rowStart, lineInput, 0, nCols);
            squaredDistanceTransform(lineInput, lineOutput, nCols, locations, boundaries);
            for (int column = 0; column < nCols; column++) {
                int index = rowStart + column;
                if (isValid(values[index], nullValue) && Double.isFinite(lineOutput[column])) {
                    double distance = Math.sqrt(lineOutput[column]);
                    if (Double.isFinite(distance)) {
                        result.values[index] = distance;
                    }
                }
            }
        }
        result.refreshRange();
        return result;
    }

    private static void squaredDistanceTransform(double[] input, double[] output, int length,
                                                 int[] locations, double[] boundaries) {
        int lastLocation = -1;
        for (int position = 0; position < length; position++) {
            if (!Double.isFinite(input[position])) {
                continue;
            }
            if (lastLocation < 0) {
                lastLocation = 0;
                locations[0] = position;
                boundaries[0] = Double.NEGATIVE_INFINITY;
                boundaries[1] = Double.POSITIVE_INFINITY;
                continue;
            }

            double intersection;
            do {
                int previous = locations[lastLocation];
                intersection = ((input[position] + position * (double) position)
                        - (input[previous] + previous * (double) previous)) / (2.0 * (position - previous));
                if (intersection <= boundaries[lastLocation]) {
                    lastLocation--;
                } else {
                    break;
                }
            } while (lastLocation >= 0);

            if (lastLocation < 0) {
                lastLocation = 0;
                locations[0] = position;
                boundaries[0] = Double.NEGATIVE_INFINITY;
                boundaries[1] = Double.POSITIVE_INFINITY;
            } else {
                lastLocation++;
                locations[lastLocation] = position;
                boundaries[lastLocation] = intersection;
                boundaries[lastLocation + 1] = Double.POSITIVE_INFINITY;
            }
        }

        if (lastLocation < 0) {
            Arrays.fill(output, 0, length, Double.POSITIVE_INFINITY);
            return;
        }

        int envelope = 0;
        for (int position = 0; position < length; position++) {
            while (boundaries[envelope + 1] < position) {
                envelope++;
            }
            double offset = position - locations[envelope];
            output[position] = offset * offset + input[locations[envelope]];
        }
    }

    private Layer filterValues(String resultName, DoublePredicate predicate) {
        if (nRows <= 0 || nCols <= 0 || values == null || values.length != (long) nRows * nCols
                || origin == null || origin.length < 2 || !Double.isFinite(resolution)) {
            throw new IllegalArgumentException("Input raster must use a valid grid.");
        }
        Layer result = new Layer(resultName, nRows, nCols, origin.clone(), resolution, nullValue);
        Arrays.fill(result.values, nullValue);
        for (int i = 0; i < values.length; i++) {
            if (isValid(values[i], nullValue) && predicate.test(values[i])) {
                result.values[i] = values[i];
            }
        }
        result.refreshRange();
        return result;
    }

    private void requireFiniteThreshold(double threshold) {
        if (!Double.isFinite(threshold)) {
            throw new IllegalArgumentException("Filter thresholds must be finite.");
        }
    }

    private void requireSameGrid(Layer that) {
        if (that == null || nRows != that.nRows || nCols != that.nCols
                || Double.compare(resolution, that.resolution) != 0
                || Double.compare(origin[0], that.origin[0]) != 0
                || Double.compare(origin[1], that.origin[1]) != 0
                || values == null || that.values == null
                || values.length != (long) nRows * nCols || that.values.length != (long) nRows * nCols) {
            throw new IllegalArgumentException("Input rasters must have matching dimensions and cell alignment.");
        }
    }

    private static boolean isValid(double value, double noDataValue) {
        return value != noDataValue && Double.isFinite(value);
    }

    public Layer focalVariety(int radius, boolean isSquare, String resultName) {
        Layer result = new Layer(resultName, nRows, nCols, origin, resolution, nullValue);
        for (int i = 0; i < nRows*nCols; i++) {
            int[] neighbors = buildNeighborhood(i, radius, isSquare);
            Set<String> v = new HashSet<>();
            for(int n: neighbors) {
                v.add(String.valueOf(this.values[n]));
            }
            result.values[i] = v.size();
        }
        result.refreshRange();
        return result;
    }

    public Layer zonalMinimum(Layer zones, String resultName) {
        Layer result = new Layer(resultName, nRows, nCols, origin, resolution, nullValue);
        HashMap<Integer, Double> zoneMin = new HashMap<>();

        for (int i = 0; i < nRows*nCols; i++) {

            if (zones.values[i] != zones.nullValue && values[i] != nullValue) {
                int zone = (int) zones.values[i];
                double value = values[i];
                zoneMin.merge(zone, value, Math::min);
            }
        }

        for (int i = 0; i < nRows*nCols; i++) {
            if (zones.values[i] != zones.nullValue) {
                int zone = (int) zones.values[i];
                result.values[i] = zoneMin.getOrDefault(zone, nullValue);
            }
        }

        result.refreshRange();
        return result;
    }

    public Layer[] slopeDirectionAndMagnitude(String directionName, String magnitudeName) {
        if (nRows <= 0 || nCols <= 0 || values == null || values.length != (long) nRows * nCols) {
            throw new IllegalArgumentException("Slope requires a valid raster grid.");
        }

        Layer direction = new Layer(directionName, nRows, nCols, origin, resolution, nullValue);
        Layer magnitude = new Layer(magnitudeName, nRows, nCols, origin, resolution, nullValue);
        Arrays.fill(direction.values, nullValue);
        Arrays.fill(magnitude.values, nullValue);

        for (int row = 0; row < nRows; row++) {
            for (int column = 0; column < nCols; column++) {
                int index = row * nCols + column;
                if (!isValidElevation(values[index])) {
                    continue;
                }

                double dzEast;
                double dzSouth;
                if (hasCompleteHornNeighborhood(row, column)) {
                    int northWest = index - nCols - 1;
                    int north = index - nCols;
                    int northEast = index - nCols + 1;
                    int west = index - 1;
                    int east = index + 1;
                    int southWest = index + nCols - 1;
                    int south = index + nCols;
                    int southEast = index + nCols + 1;
                    dzEast = ((values[northEast] + 2 * values[east] + values[southEast])
                            - (values[northWest] + 2 * values[west] + values[southWest])) / 8;
                    dzSouth = ((values[southWest] + 2 * values[south] + values[southEast])
                            - (values[northWest] + 2 * values[north] + values[northEast])) / 8;
                } else {
                    double[] localGradient = estimateLocalGradient(row, column);
                    if (localGradient == null) {
                        continue;
                    }
                    dzEast = localGradient[0];
                    dzSouth = localGradient[1];
                }
                double gradient = Math.hypot(dzEast, dzSouth);
                if (!Double.isFinite(gradient)) {
                    continue;
                }
                double aspect = gradient == 0 ? 0 : Math.toDegrees(Math.atan2(-dzEast, dzSouth));
                if (aspect < 0) {
                    aspect += 360;
                }
                direction.values[index] = aspect;
                magnitude.values[index] = Math.toDegrees(Math.atan(gradient));
            }
        }
        direction.refreshRange();
        magnitude.refreshRange();
        return new Layer[]{direction, magnitude};
    }

    private boolean hasCompleteHornNeighborhood(int row, int column) {
        if (row == 0 || row == nRows - 1 || column == 0 || column == nCols - 1) {
            return false;
        }
        int index = row * nCols + column;
        for (int offsetRow = -1; offsetRow <= 1; offsetRow++) {
            for (int offsetColumn = -1; offsetColumn <= 1; offsetColumn++) {
                if (!isValidElevation(values[index + offsetRow * nCols + offsetColumn])) {
                    return false;
                }
            }
        }
        return true;
    }

    private double[] estimateLocalGradient(int row, int column) {
        int firstRow = Math.max(0, row - 1);
        int lastRow = Math.min(nRows - 1, row + 1);
        int firstColumn = Math.max(0, column - 1);
        int lastColumn = Math.min(nCols - 1, column + 1);
        int count = 0;
        double sumX = 0;
        double sumY = 0;
        double sumZ = 0;
        for (int sampleRow = firstRow; sampleRow <= lastRow; sampleRow++) {
            for (int sampleColumn = firstColumn; sampleColumn <= lastColumn; sampleColumn++) {
                double value = values[sampleRow * nCols + sampleColumn];
                if (!isValidElevation(value)) {
                    continue;
                }
                count++;
                sumX += sampleColumn - column;
                sumY += sampleRow - row;
                sumZ += value;
            }
        }
        if (count < 3) {
            return null;
        }

        double meanX = sumX / count;
        double meanY = sumY / count;
        double meanZ = sumZ / count;
        double sumXX = 0;
        double sumXY = 0;
        double sumYY = 0;
        double sumXZ = 0;
        double sumYZ = 0;
        for (int sampleRow = firstRow; sampleRow <= lastRow; sampleRow++) {
            for (int sampleColumn = firstColumn; sampleColumn <= lastColumn; sampleColumn++) {
                double value = values[sampleRow * nCols + sampleColumn];
                if (!isValidElevation(value)) {
                    continue;
                }
                double x = sampleColumn - column - meanX;
                double y = sampleRow - row - meanY;
                double z = value - meanZ;
                sumXX += x * x;
                sumXY += x * y;
                sumYY += y * y;
                sumXZ += x * z;
                sumYZ += y * z;
            }
        }

        double determinant = sumXX * sumYY - sumXY * sumXY;
        if (!Double.isFinite(determinant) || determinant <= 0) {
            return null;
        }
        double dzEast = (sumXZ * sumYY - sumYZ * sumXY) / determinant;
        double dzSouth = (sumYZ * sumXX - sumXZ * sumXY) / determinant;
        if (!Double.isFinite(dzEast) || !Double.isFinite(dzSouth)) {
            return null;
        }
        return new double[]{dzEast, dzSouth};
    }

    private boolean isValidElevation(double value) {
        return value != nullValue && Double.isFinite(value);
    }

    private int[] buildNeighborhood(int i, int radius, boolean isSquare){
        ArrayList<Integer> neighbors = new ArrayList<Integer>();
        Integer neighborObj;

        int ix = i/nCols; int iy = i%nCols;
        for (int j = 0; j<nRows*nCols; j++) {
            int jx = j/nCols; int jy = j%nCols;
            if(Math.abs(ix-jx) <= radius && Math.abs(iy-jy) <= radius ) {
                if (isSquare || Math.sqrt((ix - jx) ^ 2 + (iy - jy) ^ 2) <= radius + 0.5) {
                    neighbors.add(j);
                }
            }
        }
        return neighbors.stream().mapToInt(Integer::intValue).toArray();
    }

    private int[] generateRandomRGBColor() {
        Random random = new Random();

        float hue = random.nextFloat() * 360f;
        float saturation = 0.4f + random.nextFloat() * 0.35f; // 50–80%
        float lightness = 0.4f + random.nextFloat() * 0.3f; // 40–60%

        return hsl2Rgb(hue, saturation, lightness);
    }

    private int[] hsl2Rgb(float h, float s, float l) {
        float c = (1 - Math.abs(2 * l - 1)) * s;
        float x = c * (1 - Math.abs((h / 60f) % 2 - 1));
        float m = l - c / 2;

        float r = 0, g = 0, b = 0;

        if (h < 60) {
            r = c; g = x;
        } else if (h < 120) {
            r = x; g = c;
        } else if (h < 180) {
            g = c; b = x;
        } else if (h < 240) {
            g = x; b = c;
        } else if (h < 300) {
            r = x; b = c;
        } else {
            r = c; b = x;
        }

        return new int[] {Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255)};
    }
}
