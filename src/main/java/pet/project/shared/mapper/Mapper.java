package pet.project.shared.mapper;

public interface Mapper<T,F> {
    T mapFrom(F f);
}