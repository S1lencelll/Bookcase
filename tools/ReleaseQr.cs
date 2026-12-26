using System;
using System.Collections.Generic;
using System.Text;

namespace StarReader
{
    // QR Model 2, byte mode, level M, mask 0. The three sizes cover GitHub
    // download URLs, including escaped non-ASCII attachment names.
    public sealed class ReleaseQr
    {
        readonly int version, size;
        readonly bool[,] dark, reserved;

        public static byte[] Pixels(string url, int scale, out int width)
        {
            var data = Encoding.UTF8.GetBytes(url);
            if (data.Length > 666 || scale < 1 || scale > 16)
                throw new ArgumentOutOfRangeException();
            var qr = new ReleaseQr(data);
            width = (qr.size + 8) * scale; // four white modules on all sides
            var image = new byte[width * width];
            for (int i = 0; i < image.Length; i++)
            {
                int x = (i % width) / scale - 4, y = (i / width) / scale - 4;
                if (x < 0 || y < 0 || x >= qr.size || y >= qr.size || !qr.dark[x, y])
                    image[i] = 255;
            }
            return image;
        }

        ReleaseQr(byte[] input)
        {
            version = input.Length <= 106 ? 6 : input.Length <= 213 ? 10 : 20;
            size = version * 4 + 17;
            dark = new bool[size, size];
            reserved = new bool[size, size];
            int[] centers = version == 6 ? new int[] { 6, 34 } :
                version == 10 ? new int[] { 6, 28, 50 } : new int[] { 6, 34, 62, 90 };
            for (int i = 0; i < size; i++)
            {
                Mark(i, 6, i % 2 == 0);
                Mark(6, i, i % 2 == 0);
            }
            Target(3, 3, true);
            Target(3, size - 4, true);
            Target(size - 4, 3, true);
            foreach (int x in centers)
                foreach (int y in centers)
                    if (!(x == 6 && (y == 6 || y == size - 7) || y == 6 && x == size - 7))
                        Target(x, y, false);
            WriteFormat();
            byte[] stream = Interleave(input, version == 6 ? 108 : version == 10 ? 216 : 669,
                version == 6 ? 4 : version == 10 ? 5 : 16, version == 6 ? 16 : 26);
            int k = 0;
            for (int col = size - 1; col > 0; col -= 2)
            {
                if (col == 6) col--;
                for (int r = 0; r < size; r++)
                {
                    int y = (col & 2) == 0 ? size - 1 - r : r;
                    for (int x = col; x >= col - 1; x--)
                    {
                        if (reserved[x, y]) continue;
                        bool bit = k < stream.Length * 8 && (stream[k / 8] & (128 >> (k % 8))) != 0;
                        dark[x, y] = bit ^ ((x + y) % 2 == 0);
                        k++;
                    }
                }
            }
            if (k / 8 != stream.Length) throw new InvalidOperationException();
        }

        void Mark(int x, int y, bool value)
        {
            reserved[x, y] = true;
            dark[x, y] = value;
        }

        void Target(int x, int y, bool finder)
        {
            int n = finder ? 4 : 2;
            for (int i = -n; i <= n; i++)
                for (int j = -n; j <= n; j++)
                {
                    if (x+i < 0 || y+j < 0 || x+i >= size || y+j >= size) continue;
                    int d = Math.Max(Math.Abs(i), Math.Abs(j));
                    Mark(x+i, y+j, finder ? d == 3 || d <= 1 : d != 1);
                }
        }

        void WriteFormat()
        {
            // Both copies of the masked level M / mask 0 format string.
            for (int i = 0; i < 15; i++)
            {
                bool bit = (0x5412 & (1 << i)) != 0;
                if (i < 8) Mark(8, i < 6 ? i : i+1, bit);
                else Mark(i == 8 ? 7 : 14-i, 8, bit);
                if (i < 8) Mark(size-1-i, 8, bit);
                else Mark(8, size-15+i, bit);
            }
            Mark(8, size-8, true);
            if (version < 7) return;
            int rem = version << 12;
            for (int i = 17; i >= 12; i--)
                if ((rem & (1 << i)) != 0) rem ^= 0x1f25 << (i-12);
            for (int i = 0; i < 18; i++)
            {
                int p = size-11 + i%3;
                bool bit = (((version << 12) | rem) & (1 << i)) != 0;
                Mark(p, i/3, bit);
                Mark(i/3, p, bit);
            }
        }

        static int Multiply(int a, int b)
        {
            int value = 0;
            for (; b > 0; b >>= 1)
            {
                if ((b & 1) != 0) value ^= a;
                a = (a << 1) ^ ((a & 128) != 0 ? 0x11d : 0);
            }
            return value;
        }

        static byte[] Interleave(byte[] input, int capacity, int blocks, int ecc)
        {
            // 4 mode bits, 8/16 length bits, bytes, then the four terminator bits.
            var data = new List<byte>(capacity);
            int count = input.Length;
            if (capacity > 108) data.Add((byte)(0x40 | count >> 12));
            data.Add((byte)((capacity == 108 ? 0x40 : 0) | (count >> 4)));
            int tail = count << 4;
            foreach (byte b in input)
            {
                data.Add((byte)(tail | (b >> 4)));
                tail = b << 4;
            }
            data.Add((byte)tail);
            for (int i = 0; data.Count < capacity; i++) data.Add((byte)(i%2 == 0 ? 0xec : 0x11));

            int[] generator = new int[ecc+1];
            generator[0] = 1;
            for (int i = 0, root = 1; i < ecc; i++, root = Multiply(root, 2))
                for (int j = i+1; j > 0; j--) generator[j] ^= Multiply(generator[j-1], root);

            byte[] stream = new byte[capacity + blocks*ecc];
            int pos = 0, shortLength = capacity/blocks, shortBlocks = blocks - capacity%blocks;
            for (int b = 0; b < blocks; b++)
            {
                int length = shortLength + (b < shortBlocks ? 0 : 1);
                int[] check = new int[ecc+1];
                for (int i = 0; i < length; i++)
                {
                    byte value = data[pos++];
                    stream[i*blocks + b - (i == shortLength ? shortBlocks : 0)] = value;
                    int lead = check[0] ^ value;
                    for (int j = 0; j < ecc; j++)
                        check[j] = check[j+1] ^ Multiply(generator[j+1], lead);
                }
                for (int i = 0; i < ecc; i++) stream[capacity+i*blocks+b] = (byte)check[i];
            }
            return stream;
        }
    }
}
