export default interface Book {
    id: number;
    title: string;
    author?: string | null;
    description?: string | null;
    copies?: number;
    copiesAvailable?: number;
    category?: string | null;
    img?: string | null;
}
