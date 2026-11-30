import { fitWithin } from "./compressImage";

describe("fitWithin", () => {
  it("shrinks the longest side to 1280 keeping the proportion", () => {
    expect(fitWithin(4000, 3000)).toEqual({ width: 1280, height: 960 });
    expect(fitWithin(3000, 4000)).toEqual({ width: 960, height: 1280 });
  });

  it("never enlarges a small image", () => {
    expect(fitWithin(640, 480)).toEqual({ width: 640, height: 480 });
  });
});
