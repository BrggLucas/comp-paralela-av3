__kernel void count_words(
    __global const uchar* wordData,
    __global const int* offsets,
    __global const int* lengths,
    __global const uchar* target,
    const int targetLength,
    const int wordCount,
    __global int* results)
{
    int i = get_global_id(0);
    if (i >= wordCount) return;

    int match = (lengths[i] == targetLength);
    int offset = offsets[i];
    for (int j = 0; match && j < targetLength; j++) {
        if (wordData[offset + j] != target[j]) match = 0;
    }
    results[i] = match;
}
