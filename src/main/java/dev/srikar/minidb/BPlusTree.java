package dev.srikar.minidb;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Integer-keyed B+ tree. Leaves hold values and are linked for efficient range scans. */
public final class BPlusTree {
    private abstract static class Node {
        final List<Integer> keys = new ArrayList<>();
        abstract boolean leaf();
    }

    private static final class Leaf extends Node {
        final List<String> values = new ArrayList<>();
        Leaf next;
        @Override boolean leaf() { return true; }
    }

    private static final class Branch extends Node {
        final List<Node> children = new ArrayList<>();
        @Override boolean leaf() { return false; }
    }

    private record Split(int separator, Node right) { }

    private final int minDegree;
    private final int maxKeys;
    private Node root = new Leaf();
    private int size;

    public BPlusTree(int minDegree) {
        if (minDegree < 2) throw new IllegalArgumentException("minDegree must be at least 2");
        this.minDegree = minDegree;
        this.maxKeys = 2 * minDegree - 1;
    }

    public int size() { return size; }

    public void put(int key, String value) {
        if (value == null) throw new IllegalArgumentException("value cannot be null");
        boolean existed = get(key) != null;
        Split split = insert(root, key, value);
        if (split != null) {
            Branch newRoot = new Branch();
            newRoot.keys.add(split.separator());
            newRoot.children.add(root);
            newRoot.children.add(split.right());
            root = newRoot;
        }
        if (!existed) size++;
    }

    public String get(int key) {
        Leaf leaf = findLeaf(key);
        int index = lowerBound(leaf.keys, key);
        return index < leaf.keys.size() && leaf.keys.get(index) == key ? leaf.values.get(index) : null;
    }

    public List<Map.Entry<Integer, String>> range(int fromInclusive, int toInclusive) {
        List<Map.Entry<Integer, String>> result = new ArrayList<>();
        if (fromInclusive > toInclusive) return result;
        Leaf leaf = findLeaf(fromInclusive);
        while (leaf != null) {
            for (int i = 0; i < leaf.keys.size(); i++) {
                int key = leaf.keys.get(i);
                if (key > toInclusive) return result;
                if (key >= fromInclusive) result.add(Map.entry(key, leaf.values.get(i)));
            }
            leaf = leaf.next;
        }
        return result;
    }

    private Split insert(Node node, int key, String value) {
        if (node.leaf()) {
            Leaf leaf = (Leaf) node;
            int index = lowerBound(leaf.keys, key);
            if (index < leaf.keys.size() && leaf.keys.get(index) == key) {
                leaf.values.set(index, value);
                return null;
            }
            leaf.keys.add(index, key);
            leaf.values.add(index, value);
            if (leaf.keys.size() <= maxKeys) return null;

            int midpoint = leaf.keys.size() / 2;
            Leaf right = new Leaf();
            right.keys.addAll(new ArrayList<>(leaf.keys.subList(midpoint, leaf.keys.size())));
            right.values.addAll(new ArrayList<>(leaf.values.subList(midpoint, leaf.values.size())));
            leaf.keys.subList(midpoint, leaf.keys.size()).clear();
            leaf.values.subList(midpoint, leaf.values.size()).clear();
            right.next = leaf.next;
            leaf.next = right;
            return new Split(right.keys.get(0), right);
        }

        Branch branch = (Branch) node;
        int childIndex = childIndex(branch.keys, key);
        Split childSplit = insert(branch.children.get(childIndex), key, value);
        if (childSplit == null) return null;
        branch.keys.add(childIndex, childSplit.separator());
        branch.children.add(childIndex + 1, childSplit.right());
        if (branch.keys.size() <= maxKeys) return null;

        int midpoint = branch.keys.size() / 2;
        int promoted = branch.keys.get(midpoint);
        Branch right = new Branch();
        right.keys.addAll(new ArrayList<>(branch.keys.subList(midpoint + 1, branch.keys.size())));
        right.children.addAll(new ArrayList<>(branch.children.subList(midpoint + 1, branch.children.size())));
        branch.keys.subList(midpoint, branch.keys.size()).clear();
        branch.children.subList(midpoint + 1, branch.children.size()).clear();
        return new Split(promoted, right);
    }

    private Leaf findLeaf(int key) {
        Node current = root;
        while (!current.leaf()) {
            Branch branch = (Branch) current;
            current = branch.children.get(childIndex(branch.keys, key));
        }
        return (Leaf) current;
    }

    private static int lowerBound(List<Integer> keys, int key) {
        int low = 0;
        int high = keys.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (keys.get(mid) < key) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private static int childIndex(List<Integer> separators, int key) {
        int index = 0;
        while (index < separators.size() && key >= separators.get(index)) index++;
        return index;
    }
}
