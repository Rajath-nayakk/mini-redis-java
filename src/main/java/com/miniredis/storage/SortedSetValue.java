package com.miniredis.storage;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Represents a Redis Sorted Set (ZSET) mapping unique String members to double scores,
 * ordered by ascending score and lexicographical member tie-breaker.
 */
public final class SortedSetValue implements RedisValue {

    public record Entry(String member, double score) implements Comparable<Entry> {
        @Override
        public int compareTo(Entry other) {
            int scoreCmp = Double.compare(this.score, other.score);
            return scoreCmp != 0 ? scoreCmp : this.member.compareTo(other.member);
        }
    }

    private final Map<String, Double> scores = new HashMap<>();
    private final NavigableSet<Entry> sorted = new TreeSet<>();

    public synchronized long zadd(Map<String, Double> additions, boolean nx, boolean xx, boolean ch) {
        long added = 0;
        long changed = 0;

        for (Map.Entry<String, Double> item : additions.entrySet()) {
            String member = item.getKey();
            double newScore = item.getValue();
            Double existingScore = scores.get(member);

            if (existingScore == null) {
                if (xx) {
                    continue;
                }
                scores.put(member, newScore);
                sorted.add(new Entry(member, newScore));
                added++;
                changed++;
            } else {
                if (nx) {
                    continue;
                }
                if (Double.compare(existingScore, newScore) != 0) {
                    sorted.remove(new Entry(member, existingScore));
                    scores.put(member, newScore);
                    sorted.add(new Entry(member, newScore));
                    changed++;
                }
            }
        }
        return ch ? changed : added;
    }

    public synchronized double zincrby(double increment, String member) {
        Double existingScore = scores.get(member);
        double updated;
        if (existingScore == null) {
            updated = increment;
        } else {
            updated = existingScore + increment;
            if (Double.isNaN(updated)) {
                throw new IllegalArgumentException("ERR resulting score is not a number (NaN)");
            }
            sorted.remove(new Entry(member, existingScore));
        }
        scores.put(member, updated);
        sorted.add(new Entry(member, updated));
        return updated;
    }

    public synchronized long zrem(List<String> members) {
        long removed = 0;
        for (String member : members) {
            Double old = scores.remove(member);
            if (old != null) {
                sorted.remove(new Entry(member, old));
                removed++;
            }
        }
        return removed;
    }

    public synchronized Double zscore(String member) {
        return scores.get(member);
    }

    public synchronized int zcard() {
        return scores.size();
    }

    public synchronized long zcount(double min, double max) {
        if (min > max) {
            return 0;
        }
        long count = 0;
        for (Entry e : sorted) {
            if (e.score() > max) {
                break;
            }
            if (e.score() >= min) {
                count++;
            }
        }
        return count;
    }

    public synchronized List<Entry> zrange(long start, long stop, boolean reverse) {
        int size = sorted.size();
        if (size == 0) {
            return List.of();
        }
        long s = start < 0 ? (long) size + start : start;
        long e = stop < 0 ? (long) size + stop : stop;
        if (s < 0) s = 0;
        if (e >= size) e = size - 1;
        if (s > e || s >= size) {
            return List.of();
        }

        List<Entry> result = new ArrayList<>((int) (e - s + 1));
        Iterator<Entry> it = reverse ? sorted.descendingIterator() : sorted.iterator();
        long idx = 0;
        while (it.hasNext() && idx <= e) {
            Entry entry = it.next();
            if (idx >= s) {
                result.add(entry);
            }
            idx++;
        }
        return result;
    }

    public synchronized List<Entry> entries() {
        return new ArrayList<>(sorted);
    }

    public synchronized boolean isEmpty() {
        return scores.isEmpty();
    }

    @Override
    public RedisType getType() {
        return RedisType.ZSET;
    }

    @Override
    public synchronized long estimatedMemoryBytes() {
        long bytes = 48L;
        for (String member : scores.keySet()) {
            bytes += 64L + member.getBytes(StandardCharsets.UTF_8).length;
        }
        return bytes;
    }
}
