package com.example.smartpromo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.rules")
public class RulesProperties {

    private double liftThreshold;
    private double ewmaAlpha;
    private double zThresholdDrop;
    private HabitProperties habit = new HabitProperties();

    public double getLiftThreshold() {
        return liftThreshold;
    }

    public void setLiftThreshold(double liftThreshold) {
        this.liftThreshold = liftThreshold;
    }

    public double getEwmaAlpha() {
        return ewmaAlpha;
    }

    public void setEwmaAlpha(double ewmaAlpha) {
        this.ewmaAlpha = ewmaAlpha;
    }

    public double getZThresholdDrop() {
        return zThresholdDrop;
    }

    public void setZThresholdDrop(double zThresholdDrop) {
        this.zThresholdDrop = zThresholdDrop;
    }

    public HabitProperties getHabit() {
        return habit;
    }

    public void setHabit(HabitProperties habit) {
        this.habit = habit;
    }

    public static class HabitProperties {
        private int minPurchases;
        private int windowStartHour;
        private int windowEndHour;

        public int getMinPurchases() {
            return minPurchases;
        }

        public void setMinPurchases(int minPurchases) {
            this.minPurchases = minPurchases;
        }

        public int getWindowStartHour() {
            return windowStartHour;
        }

        public void setWindowStartHour(int windowStartHour) {
            this.windowStartHour = windowStartHour;
        }

        public int getWindowEndHour() {
            return windowEndHour;
        }

        public void setWindowEndHour(int windowEndHour) {
            this.windowEndHour = windowEndHour;
        }
    }
}

